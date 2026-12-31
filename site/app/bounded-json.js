const MAX_BYTES = 512 * 1024;

export async function boundedBytes(response, limit = MAX_BYTES) {
  const length = Number(response.headers.get("content-length"));
  if (Number.isFinite(length) && length > limit) throw new Error("Weather service response is too large");
  if (!response.body?.getReader) throw new Error("Weather service response is unavailable");
  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > limit) { await reader.cancel(); throw new Error("Weather service response is too large"); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  return bytes;
}

export async function boundedJson(response) {
  const bytes = await boundedBytes(response);
  try {
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch { throw new Error("Weather service returned invalid data"); }
}
