import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { WebView } from 'react-native-webview';
import * as Sharing from 'expo-sharing';
import { Material, num } from './calc';
import {
  ImportResult,
  MAKERWORLD_INJECT,
  PrintOption,
  mainFilament,
  makerWorldModelUrl,
  matchPrinter,
  parseMakerWorldMessage,
  toMaterial,
} from './importers';
import { importFromUri, pickAndImport } from './fileImport';

export type ApplyData = {
  name: string;
  grams: number;
  hours: number;
  material: Material;
  mix?: { material: Material; grams: number }[];
  printerId: string | null;
  notes: string[];
};

const C = { text: '#111827', muted: '#6b7280', border: '#e5e7eb', primary: '#1d4ed8', soft: '#dbeafe', red: '#b91c1c' };
const TIMEOUT_MS = 30000;

function fmtTime(sec: number) {
  const h = Math.floor(sec / 3600);
  const m = Math.round((sec % 3600) / 60);
  return h ? `${h} h ${m} min` : `${m} min`;
}

/** Convierte un perfil importado en datos para la calculadora. */
function toApply(res: ImportResult, opt: PrintOption, current: Material): ApplyData {
  const notes: string[] = [];
  const byMat = new Map<Material, number>();
  const unknown: string[] = [];
  for (const f of opt.filaments) {
    const m = toMaterial(f.type);
    if (m) byMat.set(m, (byMat.get(m) || 0) + f.grams);
    else if (f.type) unknown.push(f.type);
  }
  const main = toMaterial(mainFilament(opt.filaments)?.type) ?? current;
  // gramos de materiales desconocidos → se cobran como el material principal
  const known = [...byMat.values()].reduce((a, b) => a + b, 0);
  if (opt.grams - known > 0.05) byMat.set(main, (byMat.get(main) || 0) + (opt.grams - known));
  const mix = [...byMat.entries()].map(([material, grams]) => ({ material, grams: Math.round(grams * 100) / 100 }));
  if (unknown.length) notes.push(`${[...new Set(unknown)].join(', ')} no está en la lista: se calculó con el $/g de ${main}.`);
  if (mix.length > 1) notes.push(`Mezcla de materiales: ${mix.map((m) => `${m.material} ${num(m.grams)} g`).join(' + ')}.`);
  const printerId = matchPrinter(opt.printer);
  if (opt.printer && !printerId) notes.push(`Perfil hecho para ${opt.printer}: el tiempo puede variar en tu impresora.`);
  return {
    name: res.name + (res.options.length > 1 ? ` — ${opt.title}` : ''),
    grams: Math.round(opt.grams * 100) / 100,
    hours: Math.round((opt.seconds / 3600) * 100) / 100,
    material: main,
    mix: mix.length > 1 ? mix : undefined,
    printerId,
    notes,
  };
}

export function ImportCard({ currentMaterial, onApply }: { currentMaterial: Material; onApply: (d: ApplyData) => void }) {
  const [link, setLink] = useState('');
  const [loadingUrl, setLoadingUrl] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<ImportResult | null>(null);
  const [selected, setSelected] = useState<string | null>(null);
  const [notes, setNotes] = useState<string[]>([]);
  const wantedProfile = useRef<string | undefined>(undefined);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const apply = (res: ImportResult, opt: PrintOption) => {
    setSelected(opt.id);
    const d = toApply(res, opt, currentMaterial);
    setNotes(d.notes);
    onApply(d);
  };

  const show = (res: ImportResult, preferId?: string) => {
    setResult(res);
    setError(null);
    const opt = res.options.find((o) => o.id === preferId) ?? res.options[0];
    apply(res, opt);
  };

  const fail = (e: unknown) => {
    setError(e instanceof Error ? e.message : String(e));
    setBusy(false);
    setLoadingUrl(null);
  };

  const readLink = (text: string) => {
    const mw = makerWorldModelUrl(text);
    if (!mw) {
      setError('Pega un enlace de un modelo de MakerWorld (makerworld.com/…/models/…). Para otros sitios, lamina el modelo e importa el .3mf o .gcode.');
      return;
    }
    setError(null);
    setResult(null);
    setBusy(true);
    wantedProfile.current = mw.profileId;
    setLoadingUrl(mw.url);
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => fail(new Error('MakerWorld no respondió. Revisa tu conexión e inténtalo de nuevo.')), TIMEOUT_MS);
  };

  const onMessage = (data: string) => {
    if (timer.current) clearTimeout(timer.current);
    setLoadingUrl(null);
    setBusy(false);
    try {
      show(parseMakerWorldMessage(data), wantedProfile.current);
    } catch (e) {
      fail(e);
    }
  };

  const pickFile = async () => {
    setError(null);
    try {
      setBusy(true);
      const res = await pickAndImport();
      setBusy(false);
      if (res) show(res);
    } catch (e) {
      fail(e);
    }
  };

  // Recibir enlaces o archivos con "Compartir → Calculadora 3D"
  const incoming = Sharing.useIncomingShare();
  useEffect(() => {
    const first = incoming.resolvedSharedPayloads[0] ?? incoming.sharedPayloads[0];
    if (!first || incoming.isResolving) return;
    const r = first as Sharing.ResolvedSharePayload;
    const text = first.value || '';
    if (makerWorldModelUrl(text)) {
      setLink(text);
      readLink(text);
    } else if (r.contentUri && r.contentType !== 'website') {
      setBusy(true);
      importFromUri(r.contentUri, r.originalName ?? undefined)
        .then((res) => {
          setBusy(false);
          show(res);
        })
        .catch(fail);
    } else {
      setError('Lo que compartiste no es un modelo de MakerWorld ni un archivo .3mf/.gcode.');
    }
    incoming.clearSharedPayloads();
  }, [incoming.isResolving, incoming.sharedPayloads.length, incoming.resolvedSharedPayloads.length]);

  useEffect(() => () => {
    if (timer.current) clearTimeout(timer.current);
  }, []);

  return (
    <View style={st.card}>
      <Text style={st.title}>Importar tiempos y filamento</Text>
      <Text style={st.hint}>Pega un enlace de MakerWorld o abre un .3mf / .gcode laminado (Bambu Studio, OrcaSlicer, PrusaSlicer, Cura).</Text>
      <View style={st.row}>
        <TextInput
          style={st.input}
          value={link}
          onChangeText={setLink}
          placeholder="https://makerworld.com/…/models/…"
          placeholderTextColor="#9ca3af"
          autoCapitalize="none"
          autoCorrect={false}
          keyboardType="url"
          returnKeyType="go"
          onSubmitEditing={() => readLink(link)}
        />
        <Pressable style={[st.btn, busy && st.disabled]} disabled={busy} onPress={() => readLink(link)}>
          <Text style={st.btnText}>Leer</Text>
        </Pressable>
      </View>
      <Pressable style={[st.outline, busy && st.disabled]} disabled={busy} onPress={pickFile}>
        <Text style={st.outlineText}>Abrir archivo .3mf / .gcode</Text>
      </Pressable>

      {busy && (
        <View style={[st.row, { marginTop: 12, alignItems: 'center' }]}>
          <ActivityIndicator color={C.primary} />
          <Text style={st.hint}>{loadingUrl ? 'Leyendo MakerWorld…' : 'Leyendo archivo…'}</Text>
        </View>
      )}
      {error && <Text style={st.error}>{error}</Text>}

      {result && (
        <View style={{ marginTop: 12 }}>
          <Text style={st.modelName} numberOfLines={2}>
            {result.name}
          </Text>
          <Text style={st.hint}>
            {result.source === 'makerworld' ? 'Perfiles de MakerWorld' : result.source === '3mf' ? 'Proyecto .3mf' : 'G-code'} · toca uno para usarlo
          </Text>
          {result.options.map((o) => {
            const on = o.id === selected;
            return (
              <Pressable key={o.id} onPress={() => apply(result, o)} style={[st.opt, on && st.optOn]}>
                <Text style={[st.optTitle, on && { color: C.primary }]} numberOfLines={2}>
                  {o.title}
                </Text>
                <Text style={st.optMeta}>
                  {fmtTime(o.seconds)} · {num(o.grams)} g
                  {o.filaments.length ? ` · ${[...new Set(o.filaments.map((f) => f.type).filter(Boolean))].join(' + ')}` : ''}
                  {o.printer ? ` · ${o.printer}` : ''}
                </Text>
              </Pressable>
            );
          })}
          {notes.map((n) => (
            <Text key={n} style={st.note}>
              • {n}
            </Text>
          ))}
        </View>
      )}

      {loadingUrl && (
        // WebView invisible: carga la página como un navegador y extrae los perfiles
        <View style={st.hidden} pointerEvents="none">
          <WebView
            source={{ uri: loadingUrl }}
            injectedJavaScript={MAKERWORLD_INJECT}
            onMessage={(e) => onMessage(e.nativeEvent.data)}
            onError={() => fail(new Error('No se pudo abrir MakerWorld.'))}
            javaScriptEnabled
            domStorageEnabled
            sharedCookiesEnabled
          />
        </View>
      )}
    </View>
  );
}

const st = StyleSheet.create({
  card: { backgroundColor: '#fff', borderRadius: 16, padding: 16, marginTop: 12, borderWidth: 1, borderColor: C.primary },
  title: { fontSize: 16, fontWeight: '700', color: C.text },
  hint: { fontSize: 12, color: C.muted, marginTop: 6, lineHeight: 17 },
  row: { flexDirection: 'row', gap: 8, marginTop: 10 },
  input: { flex: 1, minWidth: 0, borderWidth: 1, borderColor: C.border, borderRadius: 10, paddingHorizontal: 12, height: 44, fontSize: 14, color: C.text },
  btn: { backgroundColor: C.primary, borderRadius: 10, paddingHorizontal: 18, justifyContent: 'center' },
  btnText: { color: '#fff', fontWeight: '700' },
  outline: { borderWidth: 1, borderColor: C.primary, borderRadius: 10, height: 44, alignItems: 'center', justifyContent: 'center', marginTop: 8 },
  outlineText: { color: C.primary, fontWeight: '700' },
  disabled: { opacity: 0.45 },
  error: { color: C.red, fontSize: 13, marginTop: 10, lineHeight: 18 },
  modelName: { fontSize: 15, fontWeight: '700', color: C.text },
  opt: { borderWidth: 1, borderColor: C.border, borderRadius: 10, padding: 12, marginTop: 8 },
  optOn: { borderColor: C.primary, backgroundColor: C.soft },
  optTitle: { fontSize: 14, fontWeight: '600', color: C.text },
  optMeta: { fontSize: 12, color: C.muted, marginTop: 4 },
  note: { fontSize: 12, color: '#92400e', marginTop: 8, lineHeight: 17 },
  hidden: { position: 'absolute', width: 1, height: 1, opacity: 0, overflow: 'hidden', left: -10, top: -10 },
});
