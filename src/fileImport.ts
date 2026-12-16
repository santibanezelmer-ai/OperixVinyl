import { File, FileMode } from 'expo-file-system';
import { strFromU8 } from 'fflate';
import { ImportResult, gcodeResult, parse3mf } from './importers';

const CHUNK = 512 * 1024; // los datos del G-code están al inicio (Bambu) o al final (Orca/Prusa/Cura)

function nameFromUri(uri: string) {
  try {
    return decodeURIComponent(uri.split(/[\\/]/).pop() || 'archivo');
  } catch {
    return uri.split('/').pop() || 'archivo';
  }
}

/** Lee un .3mf / .gcode desde una URI local (file:// o content://). */
export async function importFromUri(uri: string, displayName?: string): Promise<ImportResult> {
  const name = displayName || nameFromUri(uri);
  const file = new File(uri);
  const lower = name.toLowerCase();

  if (lower.endsWith('.3mf')) {
    return parse3mf(await file.bytes(), name);
  }
  if (lower.endsWith('.bgcode')) {
    throw new Error('El G-code binario (.bgcode) no se puede leer. En PrusaSlicer desactiva "G-code binario" o exporta el .3mf.');
  }

  // G-code: leer solo el inicio y el final
  const size = file.size ?? 0;
  if (size > 0 && size <= CHUNK * 2) return gcodeResult(await file.text(), name);
  const h = file.open(FileMode.ReadOnly);
  try {
    const head = strFromU8(await h.readBytes(CHUNK));
    h.offset = Math.max(0, size - CHUNK);
    const tail = strFromU8(await h.readBytes(CHUNK));
    return gcodeResult(head + '\n' + tail, name);
  } finally {
    h.close();
  }
}

export async function pickAndImport(): Promise<ImportResult | null> {
  const r = await File.pickFileAsync({ mimeTypes: ['*/*'] });
  if (r.canceled) return null;
  const f = r.result;
  const name = f.name || nameFromUri(f.uri);
  if (!/\.(3mf|gcode|gco|g|bgcode)$/i.test(name)) {
    throw new Error('Elige un archivo .3mf o .gcode laminado.');
  }
  return importFromUri(f.uri, name);
}
