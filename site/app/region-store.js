const DATABASE_NAME = 'geosweep_offline_v1';
const DATABASE_VERSION = 1;
const MAX_REGIONS = 8;
const MAX_TILES = 20000;
const MAX_BYTES = 256 * 1024 * 1024;

let databasePromise;

function openDatabase() {
  if (!databasePromise) {
    databasePromise = new Promise((resolve, reject) => {
      const request = indexedDB.open(DATABASE_NAME, DATABASE_VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains('regions')) {
          db.createObjectStore('regions', { keyPath: 'id' });
        }
        if (!db.objectStoreNames.contains('tiles')) {
          db.createObjectStore('tiles', { keyPath: ['id', 'tileKey'] });
        }
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error);
      request.onblocked = () => reject(new Error('Offline region database upgrade is blocked'));
    }).catch((error) => {
      databasePromise = undefined;
      throw error;
    });
  }
  return databasePromise;
}

function requestResult(request) {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

function transactionDone(transaction) {
  return new Promise((resolve, reject) => {
    transaction.oncomplete = () => resolve();
    transaction.onabort = () => reject(transaction.error || new Error('Offline region transaction aborted'));
    transaction.onerror = () => reject(transaction.error || new Error('Offline region transaction failed'));
  });
}

function observeTransaction(transaction) {
  const done = transactionDone(transaction);
  // Transactions deliberately aborted by a limit check still have a rejected completion promise.
  done.catch(() => {});
  return done;
}

function metadata(region) {
  const { id, name, bounds, minZoom, maxZoom, count, estimatedBytes, template, center, zoom, saved, bytes } = region;
  return { id, name, bounds, minZoom, maxZoom, count, estimatedBytes, template, center, zoom, saved, bytes };
}

export async function listRegions() {
  const db = await openDatabase();
  const tx = db.transaction('regions', 'readonly');
  const done = observeTransaction(tx);
  const result = await requestResult(tx.objectStore('regions').getAll());
  await done;
  return result.map(metadata);
}

export async function createRegion(region) {
  if (!Number.isSafeInteger(region.count) || region.count < 1 ||
      !Number.isSafeInteger(region.estimatedBytes) || region.estimatedBytes < 0) {
    throw new TypeError('Invalid region size');
  }
  const db = await openDatabase();
  const tx = db.transaction('regions', 'readwrite');
  const regions = tx.objectStore('regions');
  const done = observeTransaction(tx);
  const existingRegions = await requestResult(regions.getAll());

  if (existingRegions.some((item) => item.id === region.id)) {
    tx.abort();
    throw new Error('A region with this id already exists');
  }
  if (existingRegions.length >= MAX_REGIONS) {
    tx.abort();
    throw new Error('Offline region limit reached (8)');
  }
  const reservedTiles = existingRegions.reduce((sum, item) => sum + Number(item.count || 0), 0);
  if (reservedTiles + Number(region.count || 0) > MAX_TILES) {
    tx.abort();
    throw new Error('Offline tile limit reached (20,000)');
  }

  const reservedBytes = existingRegions.reduce((sum, item) => {
    const actual = Number(item.bytes || 0);
    const estimated = Number(item.estimatedBytes || 0);
    return sum + (Number(item.saved || 0) < Number(item.count || 0) ? Math.max(actual, estimated) : actual);
  }, 0);
  const newReservation = Math.max(0, Number(region.estimatedBytes) || 0);
  if (reservedBytes + newReservation > MAX_BYTES) {
    tx.abort();
    throw new Error('Offline storage limit reached (256 MiB)');
  }

  const stored = { ...region, saved: 0, bytes: 0 };
  regions.add(stored);
  await done;
  return metadata(stored);
}

export async function saveTile(id, key, buffer) {
  if (!(buffer instanceof ArrayBuffer)) throw new TypeError('Tile data must be an ArrayBuffer');
  const db = await openDatabase();
  const tx = db.transaction(['regions', 'tiles'], 'readwrite');
  const regions = tx.objectStore('regions');
  const tiles = tx.objectStore('tiles');
  const done = observeTransaction(tx);
  const [region, existingTile, allRegions] = await Promise.all([
    requestResult(regions.get(id)),
    requestResult(tiles.get([id, key])),
    requestResult(regions.getAll())
  ]);
  if (!region) {
    tx.abort();
    throw new Error('Offline region not found');
  }

  if (!existingTile) {
    if (Number(region.saved || 0) >= Number(region.count || 0)) {
      tx.abort();
      throw new Error('All tiles for this region are already saved');
    }
    const currentActualBytes = allRegions.reduce((sum, item) => sum + Number(item.bytes || 0), 0);
    if (currentActualBytes + buffer.byteLength > MAX_BYTES) {
      tx.abort();
      throw new Error('Offline storage limit reached (256 MiB)');
    }
    region.saved = Number(region.saved || 0) + 1;
    region.bytes = Number(region.bytes || 0) + buffer.byteLength;
    tiles.add({ id, tileKey: key, buffer });
    regions.put(region);
  }
  await done;
  return metadata(region);
}

export async function readTile(id, key) {
  const db = await openDatabase();
  const tx = db.transaction('tiles', 'readonly');
  const done = observeTransaction(tx);
  const tile = await requestResult(tx.objectStore('tiles').get([id, key]));
  await done;
  return tile?.buffer;
}

export async function deleteRegion(id) {
  const db = await openDatabase();
  const tx = db.transaction(['regions', 'tiles'], 'readwrite');
  const regions = tx.objectStore('regions');
  const tiles = tx.objectStore('tiles');
  const done = observeTransaction(tx);
  tiles.delete(IDBKeyRange.bound([id, ''], [id, '\uffff']));
  regions.delete(id);
  await done;
}
