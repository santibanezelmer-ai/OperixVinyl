import { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Image,
  KeyboardAvoidingView,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';
import AsyncStorage from '@react-native-async-storage/async-storage';
import * as ImagePicker from 'expo-image-picker';
import {
  DEFAULT_SETTINGS,
  MATERIALS,
  Material,
  PRINTERS,
  Settings,
  WHOLESALE_FROM,
  calculate,
  clp,
  num,
  parseNum,
} from './src/calc';
import { exportPdf, sendWhatsApp } from './src/share';
import { ApplyData, ImportCard } from './src/ImportCard';

const STORAGE_KEY = 'calc3d.settings.v1';
const C = {
  bg: '#f3f4f6',
  card: '#ffffff',
  text: '#111827',
  muted: '#6b7280',
  border: '#e5e7eb',
  primary: '#1d4ed8',
  primarySoft: '#dbeafe',
  green: '#16a34a',
};

export default function App() {
  return (
    <SafeAreaProvider>
      <StatusBar style="dark" />
      <Calculator />
    </SafeAreaProvider>
  );
}

function Calculator() {
  // Pieza (no se guarda)
  const [name, setName] = useState('');
  const [grams, setGrams] = useState('');
  const [hours, setHours] = useState('');
  const [qty, setQty] = useState('1');
  const [material, setMaterial] = useState<Material>('PLA');
  const [mix, setMix] = useState<ApplyData['mix']>(undefined);
  const [finalPrice, setFinalPrice] = useState('');
  const [showAdvanced, setShowAdvanced] = useState(false);

  // Configuración del taller (se guarda en el teléfono)
  const [s, setS] = useState<Settings>(DEFAULT_SETTINGS);
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    AsyncStorage.getItem(STORAGE_KEY)
      .then((raw) => raw && setS({ ...DEFAULT_SETTINGS, ...JSON.parse(raw) }))
      .catch(() => {})
      .finally(() => setLoaded(true));
  }, []);
  useEffect(() => {
    if (loaded) AsyncStorage.setItem(STORAGE_KEY, JSON.stringify(s)).catch(() => {});
  }, [s, loaded]);

  const set = <K extends keyof Settings>(k: K, v: Settings[K]) => setS((prev) => ({ ...prev, [k]: v }));

  const piece = {
    name: name.trim(),
    grams: parseNum(grams),
    hours: parseNum(hours),
    qty: Math.max(1, Math.floor(parseNum(qty) || 1)),
    material,
    mix,
  };
  const result = useMemo(() => calculate(piece, s), [piece.grams, piece.hours, piece.qty, material, mix, s]);

  const applyImport = (d: ApplyData) => {
    setName(d.name);
    setGrams(num(d.grams));
    setHours(num(d.hours));
    setMaterial(d.material);
    setMix(d.mix);
    if (d.printerId) {
      const p = PRINTERS.find((x) => x.id === d.printerId);
      if (p) setS((prev) => ({ ...prev, printerId: p.id, depreciation: p.depreciation }));
    }
  };

  // En mayorista, el precio final parte en el extremo bajo del rango
  useEffect(() => {
    if (result?.kind === 'wholesale') setFinalPrice(String(result.low));
  }, [result?.kind === 'wholesale' ? result.low : null]);

  const quote = (() => {
    if (!result) return null;
    if (result.kind === 'retail') return { total: result.total, unitPrice: result.unitPrice };
    const total = Math.round(parseNum(finalPrice));
    if (!(total > 0)) return null;
    return { total, unitPrice: Math.round(total / piece.qty) };
  })();

  const doShare = async (kind: 'pdf' | 'wa') => {
    if (!quote) return;
    const q = { piece, ...quote, businessName: s.businessName.trim(), logoDataUri: s.logoDataUri };
    try {
      if (kind === 'pdf') await exportPdf(q);
      else await sendWhatsApp(q);
    } catch (e) {
      Alert.alert('No se pudo completar', kind === 'wa' ? '¿Tienes WhatsApp instalado?' : String(e));
    }
  };

  const pickLogo = async () => {
    const r = await ImagePicker.launchImageLibraryAsync({
      mediaTypes: ['images'],
      base64: true,
      quality: 0.6,
      allowsEditing: true,
    });
    if (r.canceled || !r.assets?.[0]?.base64) return;
    const a = r.assets[0];
    set('logoDataUri', `data:${a.mimeType ?? 'image/jpeg'};base64,${a.base64}`);
  };

  const resetCosts = () =>
    Alert.alert('Restablecer', '¿Volver costos y márgenes a los valores por defecto?', [
      { text: 'Cancelar', style: 'cancel' },
      {
        text: 'Restablecer',
        style: 'destructive',
        onPress: () =>
          setS((prev) => ({ ...DEFAULT_SETTINGS, businessName: prev.businessName, logoDataUri: prev.logoDataUri })),
      },
    ]);

  return (
    <SafeAreaView style={st.safe} edges={['top', 'left', 'right']}>
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView contentContainerStyle={st.scroll} keyboardShouldPersistTaps="handled">
          <Text style={st.badge}>Herramienta para makers</Text>
          <Text style={st.h1}>Calculadora de costos de impresión 3D</Text>
          <Text style={st.lead}>
            Calcula cuánto te cuesta imprimir una pieza y cuánto cobrar. Tus costos y márgenes quedan guardados en
            este teléfono.
          </Text>

          <ImportCard currentMaterial={material} onApply={applyImport} />

          {/* 1 · Pieza */}
          <Card n={1} title="La pieza">
            <Field label="Nombre de la pieza — opcional">
              <TextInput style={st.input} value={name} onChangeText={setName} placeholder="Ej. Soporte de audífonos" placeholderTextColor="#9ca3af" />
            </Field>
            <View style={st.row}>
              <NumField label="Filamento" unit="g" value={grams} onChange={setGrams} placeholder="50" />
              <NumField label="Impresión" unit="h" value={hours} onChange={setHours} placeholder="3,5" />
              <NumField label="Cantidad" value={qty} onChange={setQty} integer />
            </View>
            <Text style={st.hint}>Gramos y horas los entrega tu slicer (Bambu Studio, OrcaSlicer, PrusaSlicer…).</Text>
          </Card>

          {/* 2 · Material */}
          <Card n={2} title="Material">
            <View style={st.segment}>
              {MATERIALS.map((m) => (
                <Pressable key={m} onPress={() => {
                    setMaterial(m);
                    setMix(undefined);
                  }} style={[st.segItem, material === m && st.segItemOn]}>
                  <Text style={[st.segText, material === m && st.segTextOn]}>{m}</Text>
                </Pressable>
              ))}
            </View>
            <View style={st.row}>
              {MATERIALS.map((m) => (
                <NumField
                  key={m}
                  label={`${m} ($/g)`}
                  value={String(s.pricePerGram[m])}
                  onChange={(t) => set('pricePerGram', { ...s.pricePerGram, [m]: parseNum(t) || 0 })}
                />
              ))}
            </View>
            <Text style={st.hint}>Precio por gramo = precio del rollo ÷ gramos del rollo (ej. $20.000 ÷ 1.000 g = $20/g).</Text>
          </Card>

          {/* 3 · Máquina */}
          <Card n={3} title="Máquina">
            <Text style={st.label}>Impresora</Text>
            <View style={st.chips}>
              {PRINTERS.map((p) => {
                const on = s.printerId === p.id;
                return (
                  <Pressable
                    key={p.id}
                    onPress={() => setS((prev) => ({ ...prev, printerId: p.id, depreciation: p.depreciation }))}
                    style={[st.chip, on && st.chipOn]}
                  >
                    <Text style={[st.chipText, on && st.chipTextOn]}>
                      {p.name}
                      {p.id !== 'custom' ? ` · $${p.depreciation}/h` : ''}
                    </Text>
                  </Pressable>
                );
              })}
            </View>
            <Text style={st.hint}>Elegir un modelo precarga su depreciación (precio de compra ÷ 5.000 h de vida útil).</Text>
            <View style={st.row}>
              <NumField label="Depreciación" prefix="$" unit="/h" value={String(s.depreciation)} onChange={(t) => set('depreciation', parseNum(t) || 0)} />
            </View>
            <Pressable onPress={() => setShowAdvanced((v) => !v)} style={st.disclosure}>
              <Text style={st.disclosureText}>{showAdvanced ? '▾' : '▸'} Configuración avanzada (luz, desgaste de boquilla)</Text>
            </Pressable>
            {showAdvanced && (
              <View style={st.row}>
                <NumField label="Electricidad" prefix="$" unit="/h" value={String(s.electricity)} onChange={(t) => set('electricity', parseNum(t) || 0)} />
                <NumField label="Desgaste boquilla" prefix="$" unit="/h" value={String(s.nozzleWear)} onChange={(t) => set('nozzleWear', parseNum(t) || 0)} />
              </View>
            )}
          </Card>

          {/* 4 · Márgenes */}
          <Card n={4} title="Márgenes">
            <View style={st.row}>
              <NumField label="Multiplicador (1–10 u.)" unit="x" value={String(s.multiplier)} onChange={(t) => set('multiplier', parseNum(t) || 0)} />
              <NumField label="Precio mínimo pedido" prefix="$" value={String(s.minOrder)} onChange={(t) => set('minOrder', parseNum(t) || 0)} />
            </View>
            <Text style={st.hint}>
              Precio = costo × multiplicador ({num(s.multiplier)}x = margen de {num((s.multiplier - 1) * 100)} %). Mínimo 0 = sin piso.
            </Text>
            <View style={st.row}>
              <NumField label={`Mayorista ${WHOLESALE_FROM}+ bajo`} unit="%" value={String(s.wholesaleLow)} onChange={(t) => set('wholesaleLow', parseNum(t) || 0)} />
              <NumField label={`Mayorista ${WHOLESALE_FROM}+ alto`} unit="%" value={String(s.wholesaleHigh)} onChange={(t) => set('wholesaleHigh', parseNum(t) || 0)} />
            </View>
            <Pressable onPress={resetCosts} style={st.linkBtn}>
              <Text style={st.linkBtnText}>Restablecer costos y márgenes</Text>
            </Pressable>
          </Card>

          {/* 5 · Negocio */}
          <Card n={5} title="Tu negocio (opcional)">
            <Text style={st.hint}>Para el PDF y el mensaje de WhatsApp que le mandas a tu cliente.</Text>
            <Field label="Nombre de tu negocio">
              <TextInput style={st.input} value={s.businessName} onChangeText={(t) => set('businessName', t)} placeholder="Ej. Taller 3D Ñuñoa" placeholderTextColor="#9ca3af" />
            </Field>
            <Text style={st.label}>Logo — aparece en el PDF</Text>
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}>
              {s.logoDataUri ? <Image source={{ uri: s.logoDataUri }} style={st.logo} resizeMode="contain" /> : null}
              <Pressable onPress={pickLogo} style={st.outlineBtn}>
                <Text style={st.outlineBtnText}>{s.logoDataUri ? 'Cambiar logo' : '+ Subir logo'}</Text>
              </Pressable>
              {s.logoDataUri ? (
                <Pressable onPress={() => set('logoDataUri', null)}>
                  <Text style={{ color: C.muted }}>Quitar</Text>
                </Pressable>
              ) : null}
            </View>
          </Card>

          {/* Resultado */}
          <ResultCard result={result} qty={piece.qty} material={material} grams={piece.grams} hours={piece.hours}
            pricePerGram={s.pricePerGram[material]} multiplier={s.multiplier} s={s}
            mix={mix && mix.length > 1 && Math.abs(mix.reduce((a, m) => a + m.grams, 0) - piece.grams) < 0.05 ? mix : undefined}
            finalPrice={finalPrice} setFinalPrice={setFinalPrice} />

          {result && (
            <>
              <View style={[st.row, { marginTop: 12 }]}>
                <Pressable disabled={!quote} onPress={() => doShare('pdf')} style={[st.outlineBtn, { flex: 1 }, !quote && st.disabled]}>
                  <Text style={st.outlineBtnText}>Exportar PDF</Text>
                </Pressable>
                <Pressable disabled={!quote} onPress={() => doShare('wa')} style={[st.waBtn, { flex: 1 }, !quote && st.disabled]}>
                  <Text style={st.waBtnText}>Enviar por WhatsApp</Text>
                </Pressable>
              </View>
              <Text style={[st.hint, { textAlign: 'center' }]}>Ni el PDF ni el mensaje incluyen tus costos ni tu margen.</Text>
            </>
          )}
          <View style={{ height: 40 }} />
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

function ResultCard(props: {
  result: ReturnType<typeof calculate>;
  qty: number;
  material: Material;
  grams: number;
  hours: number;
  pricePerGram: number;
  multiplier: number;
  mix?: ApplyData['mix'];
  s: Settings;
  finalPrice: string;
  setFinalPrice: (t: string) => void;
}) {
  const { result: r, qty } = props;
  if (!r)
    return (
      <View style={[st.card, { alignItems: 'center', paddingVertical: 28 }]}>
        <Text style={{ color: C.text, fontWeight: '600' }}>Tu resultado aparecerá aquí</Text>
        <Text style={[st.hint, { textAlign: 'center' }]}>Ingresa los gramos y las horas de la pieza para empezar.</Text>
      </View>
    );
  const units = `${qty} ${qty === 1 ? 'unidad' : 'unidades'}`;
  return (
    <View>
      <View style={st.hero}>
        {r.kind === 'retail' ? (
          <>
            <Text style={st.heroLabel}>Precio de venta sugerido</Text>
            <Text style={st.heroValue}>{clp(r.total)}</Text>
            <Text style={st.heroSub}>{qty === 1 ? 'por 1 unidad' : `${clp(r.unitPrice)} por unidad · ${units}`}</Text>
            {r.minApplied && (
              <Text style={st.heroPill}>Se aplicó el precio mínimo ({clp(r.rawTotal)} quedaba bajo el piso)</Text>
            )}
          </>
        ) : (
          <>
            <Text style={st.heroLabel}>Pedido mayorista — rango sugerido</Text>
            <Text style={st.heroValue}>
              {clp(r.low)} – {clp(r.high)}
            </Text>
            <Text style={st.heroSub}>
              {clp(r.unitLow)} a {clp(r.unitHigh)} por unidad · {units}
            </Text>
          </>
        )}
      </View>

      {r.kind === 'wholesale' && (
        <View style={[st.card, { marginTop: 12 }]}>
          <NumField label="Precio final para el cliente (total)" prefix="$" value={props.finalPrice} onChange={props.setFinalPrice} integer />
          <Text style={st.hint}>El rango es solo una guía: define el total que verá tu cliente en el PDF y en WhatsApp.</Text>
        </View>
      )}

      <View style={[st.card, { marginTop: 12 }]}>
        <Text style={st.cardTitle}>Desglose del costo</Text>
        <Line label="Máquina por unidad" detail={`${num(props.hours)} h × ${clp(r.machineRate)}/h`} value={clp(r.machineUnit)} />
        <Line label="Material por unidad" detail={props.mix ? props.mix.map((m) => `${m.material} ${num(m.grams)} g`).join(' + ') : `${num(props.grams)} g × ${clp(props.pricePerGram)}/g (${props.material})`} value={clp(r.materialUnit)} />
        <Line label="Costo por unidad" value={clp(r.unitCost)} />
        <Line label={`Costo total (${units})`} value={clp(r.totalCost)} bold />
        {r.kind === 'retail' ? (
          <Line label="Ganancia estimada" detail={`${num(props.multiplier)}x el costo`} value={clp(r.profit)} green />
        ) : (
          <Text style={st.hint}>
            Desde {WHOLESALE_FROM} unidades el rango usa márgenes de {num(props.s.wholesaleLow)} % a {num(props.s.wholesaleHigh)} % sobre el costo.
          </Text>
        )}
      </View>
    </View>
  );
}

function Card({ n, title, children }: { n: number; title: string; children: React.ReactNode }) {
  return (
    <View style={st.card}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 10, marginBottom: 4 }}>
        <View style={st.num}>
          <Text style={st.numText}>{n}</Text>
        </View>
        <Text style={st.cardTitle}>{title}</Text>
      </View>
      {children}
    </View>
  );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <View style={{ marginTop: 10 }}>
      <Text style={st.label}>{label}</Text>
      {children}
    </View>
  );
}

function NumField(props: {
  label: string;
  value: string;
  onChange: (t: string) => void;
  unit?: string;
  prefix?: string;
  placeholder?: string;
  integer?: boolean;
}) {
  const [text, setText] = useState(props.value);
  // Mantener el texto local mientras se escribe ("3," no debe perderse)
  useEffect(() => {
    if ((parseNum(text) || 0) !== (parseNum(props.value) || 0)) setText(props.value === 'NaN' ? '' : props.value);
  }, [props.value]);
  return (
    <View style={{ flex: 1, marginTop: 10 }}>
      <Text style={st.label} numberOfLines={1}>
        {props.label}
      </Text>
      <View style={st.inputWrap}>
        {props.prefix ? <Text style={st.affix}>{props.prefix}</Text> : null}
        <TextInput
          style={st.inputBare}
          value={text}
          onChangeText={(t) => {
            setText(t);
            props.onChange(t);
          }}
          keyboardType={props.integer ? 'number-pad' : 'decimal-pad'}
          placeholder={props.placeholder}
          placeholderTextColor="#9ca3af"
          selectTextOnFocus
        />
        {props.unit ? <Text style={st.affix}>{props.unit}</Text> : null}
      </View>
    </View>
  );
}

function Line({ label, detail, value, bold, green }: { label: string; detail?: string; value: string; bold?: boolean; green?: boolean }) {
  return (
    <View style={[st.line, bold && st.lineBold]}>
      <View style={{ flex: 1 }}>
        <Text style={[st.lineLabel, bold && { fontWeight: '700' }]}>{label}</Text>
        {detail ? <Text style={st.lineDetail}>{detail}</Text> : null}
      </View>
      <Text style={[st.lineValue, bold && { fontWeight: '700', fontSize: 17 }, green && { color: C.green }]}>{value}</Text>
    </View>
  );
}

const st = StyleSheet.create({
  safe: { flex: 1, backgroundColor: C.bg },
  scroll: { padding: 16 },
  badge: {
    alignSelf: 'flex-start', backgroundColor: C.primarySoft, color: C.primary, fontSize: 12, fontWeight: '600',
    paddingHorizontal: 10, paddingVertical: 4, borderRadius: 999, overflow: 'hidden',
  },
  h1: { fontSize: 26, fontWeight: '800', color: C.text, marginTop: 10 },
  lead: { fontSize: 14, color: C.muted, marginTop: 6, marginBottom: 8, lineHeight: 20 },
  card: { backgroundColor: C.card, borderRadius: 16, padding: 16, marginTop: 12, borderWidth: 1, borderColor: C.border },
  cardTitle: { fontSize: 16, fontWeight: '700', color: C.text },
  num: { width: 24, height: 24, borderRadius: 12, backgroundColor: C.primary, alignItems: 'center', justifyContent: 'center' },
  numText: { color: '#fff', fontSize: 12, fontWeight: '700' },
  label: { fontSize: 13, color: '#374151', marginBottom: 6 },
  hint: { fontSize: 12, color: C.muted, marginTop: 8, lineHeight: 17 },
  input: { borderWidth: 1, borderColor: C.border, borderRadius: 10, paddingHorizontal: 12, height: 44, fontSize: 15, color: C.text },
  inputWrap: { overflow: 'hidden', flexDirection: 'row', alignItems: 'center', borderWidth: 1, borderColor: C.border, borderRadius: 10, paddingHorizontal: 10, height: 44 },
  inputBare: { flex: 1, minWidth: 0, width: '100%', fontSize: 15, color: C.text, paddingVertical: 0 },
  affix: { color: C.muted, fontSize: 14, marginHorizontal: 2 },
  row: { flexDirection: 'row', gap: 10 },
  segment: { flexDirection: 'row', backgroundColor: C.bg, borderRadius: 10, padding: 3, marginTop: 10 },
  segItem: { flex: 1, paddingVertical: 9, alignItems: 'center', borderRadius: 8 },
  segItemOn: { backgroundColor: '#fff', shadowColor: '#000', shadowOpacity: 0.08, shadowRadius: 3, shadowOffset: { width: 0, height: 1 }, elevation: 1 },
  segText: { color: C.muted, fontWeight: '600' },
  segTextOn: { color: C.primary },
  chips: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  chip: { borderWidth: 1, borderColor: C.border, borderRadius: 999, paddingHorizontal: 12, paddingVertical: 8 },
  chipOn: { borderColor: C.primary, backgroundColor: C.primarySoft },
  chipText: { fontSize: 13, color: C.text },
  chipTextOn: { color: C.primary, fontWeight: '600' },
  disclosure: { marginTop: 14 },
  disclosureText: { color: C.primary, fontSize: 13, fontWeight: '600' },
  linkBtn: { marginTop: 14, alignSelf: 'flex-start' },
  linkBtnText: { color: C.primary, fontWeight: '600', fontSize: 13 },
  outlineBtn: { borderWidth: 1, borderColor: C.primary, borderRadius: 10, paddingHorizontal: 14, height: 46, alignItems: 'center', justifyContent: 'center' },
  outlineBtnText: { color: C.primary, fontWeight: '700' },
  waBtn: { backgroundColor: C.green, borderRadius: 10, height: 46, alignItems: 'center', justifyContent: 'center' },
  waBtnText: { color: '#fff', fontWeight: '700' },
  disabled: { opacity: 0.45 },
  logo: { width: 64, height: 64, borderRadius: 8, borderWidth: 1, borderColor: C.border },
  hero: { backgroundColor: C.primary, borderRadius: 16, padding: 20, marginTop: 16 },
  heroLabel: { color: '#bfdbfe', fontSize: 13 },
  heroValue: { color: '#fff', fontSize: 34, fontWeight: '800', marginTop: 4 },
  heroSub: { color: '#dbeafe', fontSize: 13, marginTop: 4 },
  heroPill: {
    color: '#fff', backgroundColor: 'rgba(255,255,255,0.18)', fontSize: 12, marginTop: 10, alignSelf: 'flex-start',
    paddingHorizontal: 10, paddingVertical: 4, borderRadius: 999, overflow: 'hidden',
  },
  line: { flexDirection: 'row', alignItems: 'center', paddingVertical: 10, borderBottomWidth: 1, borderBottomColor: C.border },
  lineBold: { borderTopWidth: 1, borderTopColor: C.text, borderBottomWidth: 0, marginTop: 4 },
  lineLabel: { fontSize: 14, color: C.text },
  lineDetail: { fontSize: 12, color: C.muted, marginTop: 2 },
  lineValue: { fontSize: 15, color: C.text, fontWeight: '600' },
});
