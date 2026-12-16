// Lectores de datos de impresión: MakerWorld (vía WebView), .3mf laminado y .gcode.
import { strFromU8, unzipSync } from 'fflate';
import { Material, PRINTERS } from './calc';

export type FilamentUse = { type: string; grams: number; color?: string };

/** Un perfil / placa importable */
export type PrintOption = {
  id: string;
  title: string;
  seconds: number;
  grams: number;
  filaments: FilamentUse[];
  printer?: string; // nombre de impresora tal como viene (A1, P1S…)
};

export type ImportResult = {
  source: 'makerworld' | '3mf' | 'gcode';
  name: string; // título del modelo o nombre de archivo
  options: PrintOption[];
};

// ---------- utilidades ----------

/** Convierte el tipo de filamento a uno de los materiales de la calculadora. */
export function toMaterial(type: string | undefined): Material | null {
  const t = (type || '').toUpperCase();
  if (t.includes('PETG') || t.includes('PET-G') || t === 'PET') return 'PETG';
  if (t.includes('TPU') || t.includes('TPE') || t.includes('FLEX')) return 'TPU';
  if (t.includes('PLA')) return 'PLA';
  return null;
}

/** Material principal (el de más gramos). */
export function mainFilament(f: FilamentUse[]): FilamentUse | undefined {
  return [...f].sort((a, b) => b.grams - a.grams)[0];
}

/** Busca la impresora de la lista que coincide con el nombre ("A1", "A1 mini", "P1S"…). */
export function matchPrinter(name?: string): string | null {
  if (!name) return null;
  const n = name.toLowerCase().replace(/bambu\s*lab\s*/g, '').replace(/\s+/g, ' ').trim();
  const hit = PRINTERS.find((p) => p.id !== 'custom' && p.name.toLowerCase().replace('bambu lab ', '') === n);
  return hit?.id ?? null;
}

/** "1d 2h 3m 4s", "2h 3m", "35m 10s", "01:02:03" → segundos */
export function parseDuration(s: string): number {
  const str = s.trim();
  const hms = str.match(/^(\d+):(\d{1,2}):(\d{1,2})$/);
  if (hms) return +hms[1] * 3600 + +hms[2] * 60 + +hms[3];
  let total = 0;
  let found = false;
  for (const [, v, u] of str.matchAll(/(\d+(?:\.\d+)?)\s*([dhms])/gi)) {
    found = true;
    total += +v * { d: 86400, h: 3600, m: 60, s: 1 }[u.toLowerCase() as 'd' | 'h' | 'm' | 's'];
  }
  return found ? Math.round(total) : NaN;
}

const sum = (a: number[]) => a.reduce((x, y) => x + y, 0);
const nums = (s: string) => s.split(/[,;]/).map((x) => parseFloat(x)).filter((x) => !isNaN(x));

// ---------- MakerWorld ----------

/** Acepta enlaces de MakerWorld (con o sin idioma, con #profileId=…) */
export function makerWorldModelUrl(input: string): { url: string; profileId?: string } | null {
  const m = input.match(/https?:\/\/(?:www\.)?makerworld\.com(?:\.cn)?\/(?:[a-z]{2}(?:-[a-z]{2})?\/)?models\/(\d+)[^\s#]*(?:#profileId-?=?(\d+))?/i);
  if (!m) return null;
  return { url: `https://makerworld.com/en/models/${m[1]}`, profileId: m[2] };
}

/** Script que se inyecta en el WebView: espera __NEXT_DATA__ y envía los perfiles. */
export const MAKERWORLD_INJECT = `
(function () {
  var tries = 0;
  function send(o) { window.ReactNativeWebView.postMessage(JSON.stringify(o)); }
  function attempt() {
    tries++;
    try {
      var el = document.getElementById('__NEXT_DATA__');
      if (el) {
        var d = JSON.parse(el.textContent);
        var des = d && d.props && d.props.pageProps && d.props.pageProps.design;
        if (des && des.instances) {
          send({ ok: true, title: des.title, instances: des.instances.map(function (i) {
            var mi = (i.extention && i.extention.modelInfo) || {};
            return { id: i.id, title: i.title, prediction: i.prediction, weight: i.weight, isDefault: i.isDefault,
              filaments: i.instanceFilaments || [], printer: mi.compatibility && mi.compatibility.devProductName };
          }) });
          return;
        }
      }
    } catch (e) { send({ ok: false, error: String(e) }); return; }
    if (tries < 40) setTimeout(attempt, 500);
    else send({ ok: false, error: 'not_found' });
  }
  attempt();
})();
true;`;

export function parseMakerWorldMessage(raw: string): ImportResult {
  const msg = JSON.parse(raw);
  if (!msg.ok) throw new Error(msg.error === 'not_found' ? 'No encontré perfiles de impresión en esa página.' : String(msg.error));
  const options: PrintOption[] = (msg.instances as any[])
    .filter((i) => i.prediction > 0 && i.weight > 0)
    .sort((a, b) => Number(b.isDefault) - Number(a.isDefault))
    .map((i) => ({
      id: String(i.id),
      title: i.title || `Perfil ${i.id}`,
      seconds: Number(i.prediction),
      grams: Number(i.weight),
      filaments: (i.filaments as any[]).map((f) => ({ type: String(f.type), grams: parseFloat(f.usedG) || 0, color: f.color })),
      printer: i.printer,
    }));
  if (!options.length) throw new Error('El modelo no tiene perfiles con tiempo y gramos.');
  return { source: 'makerworld', name: msg.title || 'Modelo de MakerWorld', options };
}

// ---------- .3mf (Bambu Studio / OrcaSlicer) ----------

function attr(tag: string, name: string): string | undefined {
  return tag.match(new RegExp(`\\b${name}="([^"]*)"`))?.[1];
}
function meta(block: string, key: string): string | undefined {
  const m = block.match(new RegExp(`<metadata[^>]*key="${key}"[^>]*value="([^"]*)"`));
  return m?.[1];
}

export function parse3mf(bytes: Uint8Array, fileName: string): ImportResult {
  let files: Record<string, Uint8Array>;
  try {
    files = unzipSync(bytes, {
      filter: (f) => /^Metadata\/(slice_info\.config|project_settings\.config)$/i.test(f.name) || /^Metadata\/plate_\d+\.gcode$/i.test(f.name),
    });
  } catch {
    throw new Error('El archivo no es un .3mf válido.');
  }
  const key = (re: RegExp) => Object.keys(files).find((k) => re.test(k));
  const sliceKey = key(/slice_info\.config$/i);
  const settingsKey = key(/project_settings\.config$/i);
  let printer: string | undefined;
  if (settingsKey) {
    try {
      const ps = JSON.parse(strFromU8(files[settingsKey]));
      printer = ps.printer_model || undefined;
    } catch {}
  }

  const options: PrintOption[] = [];
  if (sliceKey) {
    const xml = strFromU8(files[sliceKey]);
    for (const [, block] of xml.matchAll(/<plate>([\s\S]*?)<\/plate>/g)) {
      const seconds = parseFloat(meta(block, 'prediction') || '');
      const filaments: FilamentUse[] = [...block.matchAll(/<filament\b[^>]*\/?>/g)].map(([tag]) => ({
        type: attr(tag, 'type') || '',
        grams: parseFloat(attr(tag, 'used_g') || '0'),
        color: attr(tag, 'color'),
      }));
      const grams = parseFloat(meta(block, 'weight') || '') || sum(filaments.map((f) => f.grams));
      if (!(seconds > 0) || !(grams > 0)) continue;
      const idx = meta(block, 'index') || String(options.length + 1);
      options.push({ id: `plate-${idx}`, title: `Placa ${idx}`, seconds, grams, filaments, printer });
    }
  }
  // Sin slice_info: probar con el G-code embebido (archivos .gcode.3mf)
  if (!options.length) {
    for (const k of Object.keys(files).filter((k) => /plate_\d+\.gcode$/i.test(k)).sort()) {
      const g = parseGcode(strFromU8(files[k]));
      if (g) options.push({ ...g, id: k, title: `Placa ${k.match(/plate_(\d+)/i)?.[1]}`, printer: g.printer ?? printer });
    }
  }
  if (!options.length) {
    throw new Error('Este .3mf no está laminado. Ábrelo en Bambu Studio u OrcaSlicer, pulsa "Laminar placa" y guarda el proyecto.');
  }
  if (options.length > 1) {
    options.unshift({
      id: 'all',
      title: `Todas las placas (${options.length})`,
      seconds: sum(options.map((o) => o.seconds)),
      grams: sum(options.map((o) => o.grams)),
      filaments: options.flatMap((o) => o.filaments),
      printer,
    });
  }
  return { source: '3mf', name: fileName.replace(/\.(gcode\.)?3mf$/i, ''), options };
}

// ---------- .gcode (Bambu Studio, OrcaSlicer, PrusaSlicer, Cura) ----------

type GcodeData = Omit<PrintOption, 'id' | 'title'>;

/** Lee los comentarios del G-code. Basta con el inicio y el final del archivo. */
export function parseGcode(text: string): GcodeData | null {
  const get = (re: RegExp) => text.match(re)?.[1];

  // Tiempo
  let seconds = NaN;
  const timeStr =
    get(/;\s*total estimated time:\s*([^;\n]+)/i) ?? // Bambu
    get(/;\s*estimated printing time \(normal mode\)\s*=\s*([^\n]+)/i) ?? // Orca / Prusa
    get(/;\s*estimated printing time\s*=\s*([^\n]+)/i);
  if (timeStr) seconds = parseDuration(timeStr);
  if (isNaN(seconds)) {
    const cura = get(/;TIME:(\d+)/); // Cura
    if (cura) seconds = +cura;
  }

  // Gramos
  let grams = NaN;
  const total = get(/;\s*total filament weight \[g\]\s*[:=]\s*([\d.]+)/i) ?? get(/;\s*total filament used \[g\]\s*[:=]\s*([\d.]+)/i);
  const perFilament = get(/;\s*filament used \[g\]\s*[:=]\s*([^\n]+)/i);
  const perList = perFilament ? nums(perFilament) : [];
  if (total) grams = parseFloat(total);
  else if (perList.length) grams = sum(perList);
  if (isNaN(grams)) {
    // Cura: ;Filament used: 1.23456m  → gramos aprox. con PLA 1,75 mm (1 m ≈ 2,98 g)
    const m = get(/;Filament used:\s*([\d.]+)m/i);
    if (m) grams = Math.round(parseFloat(m) * 2.98 * 10) / 10;
  }
  if (!(seconds > 0) || !(grams > 0)) return null;

  const types = (get(/;\s*filament_type\s*=\s*([^\n]+)/i) ?? get(/;\s*filament_type:\s*([^\n]+)/i) ?? '').split(/[;,]/).map((s) => s.trim()).filter(Boolean);
  const filaments: FilamentUse[] = perList.length
    ? perList.map((g, i) => ({ type: types[i] || types[0] || '', grams: g }))
    : [{ type: types[0] || '', grams }];
  const printer = get(/;\s*printer_model\s*=\s*([^\n]+)/i)?.trim();
  return { seconds, grams: Math.round(grams * 100) / 100, filaments: filaments.filter((f) => f.grams > 0), printer };
}

export function gcodeResult(text: string, fileName: string): ImportResult {
  const g = parseGcode(text);
  if (!g) throw new Error('No encontré el tiempo ni los gramos en ese G-code. ¿Viene de Bambu Studio, OrcaSlicer, PrusaSlicer o Cura?');
  return { source: 'gcode', name: fileName.replace(/\.(bgcode|gcode|gco|g)$/i, ''), options: [{ ...g, id: 'gcode', title: 'G-code' }] };
}
