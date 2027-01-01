const DATABASE_NAME = 'geosweep_drive_tracks_v1';
const DATABASE_VERSION = 1;
const STORE_NAME = 'points';
const MAX_TRACK_POINTS = 20000;

let databasePromise;

function openDatabase() {
  if (!databasePromise) {
    databasePromise = new Promise((resolve, reject) => {
      const request = indexedDB.open(DATABASE_NAME, DATABASE_VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains(STORE_NAME)) {
          db.createObjectStore(STORE_NAME, { autoIncrement: true });
        }
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error || new Error('Track database could not be opened'));
      request.onblocked = () => reject(new Error('Track database upgrade is blocked'));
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
    request.onerror = () => reject(request.error || new Error('Track database request failed'));
  });
}

function transactionDone(transaction) {
  return new Promise((resolve, reject) => {
    transaction.oncomplete = () => resolve();
    transaction.onabort = () => reject(transaction.error || new Error('Track transaction aborted'));
    transaction.onerror = () => reject(transaction.error || new Error('Track transaction failed'));
  });
}

export async function countTracks() {
  const db = await openDatabase();
  const tx = db.transaction(STORE_NAME, 'readonly');
  const done = transactionDone(tx);
  const [count] = await Promise.all([requestResult(tx.objectStore(STORE_NAME).count()), done]);
  return count;
}

export async function readTracks() {
  const db = await openDatabase();
  const tx = db.transaction(STORE_NAME, 'readonly');
  const done = transactionDone(tx);
  const [features] = await Promise.all([requestResult(tx.objectStore(STORE_NAME).getAll()), done]);
  return features;
}

export async function clearTracks() {
  const db = await openDatabase();
  const tx = db.transaction(STORE_NAME, 'readwrite');
  const done = transactionDone(tx);
  tx.objectStore(STORE_NAME).clear();
  await done;
}

export async function appendTrack(feature) {
  const db = await openDatabase();
  const tx = db.transaction(STORE_NAME, 'readwrite');
  const store = tx.objectStore(STORE_NAME);
  const done = transactionDone(tx);
  let count;
  try { count = await requestResult(store.count()); }
  catch (error) { await done.catch(() => {}); throw error; }
  if (count >= MAX_TRACK_POINTS) {
    tx.abort();
    done.catch(() => {});
    throw new RangeError('Track point limit reached (20,000)');
  }
  store.add(feature);
  await done;
  return count + 1;
}
