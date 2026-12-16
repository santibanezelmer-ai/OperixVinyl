// Lógica de cálculo — misma regla que la calculadora web de referencia.
// costo máquina/h = depreciación + electricidad + desgaste de boquilla
// costo unidad   = horas × costo máquina/h + gramos × $/g del material
// 1 a 10 unidades: total = costo total × multiplicador (con precio mínimo por pedido)
// 11+ unidades:    rango = costo total × (1 + margen bajo) … costo total × (1 + margen alto)

export type Material = 'PLA' | 'PETG' | 'TPU';

export const MATERIALS: Material[] = ['PLA', 'PETG', 'TPU'];

export type Printer = { id: string; name: string; depreciation: number };

export const PRINTERS: Printer[] = [
  { id: 'a1mini', name: 'Bambu Lab A1 Mini', depreciation: 74 },
  { id: 'a1', name: 'Bambu Lab A1', depreciation: 97 },
  { id: 'p2s', name: 'Bambu Lab P2S', depreciation: 139 },
  { id: 'p1s', name: 'Bambu Lab P1S', depreciation: 153 },
  { id: 'custom', name: 'Otra / personalizada', depreciation: 184 },
];

export const WHOLESALE_FROM = 11;

export type Settings = {
  pricePerGram: Record<Material, number>;
  printerId: string;
  depreciation: number;
  electricity: number;
  nozzleWear: number;
  multiplier: number;
  minOrder: number;
  wholesaleLow: number; // %
  wholesaleHigh: number; // %
  businessName: string;
  logoDataUri: string | null;
};

export const DEFAULT_SETTINGS: Settings = {
  pricePerGram: { PLA: 20, PETG: 24, TPU: 28 },
  printerId: 'custom',
  depreciation: 184,
  electricity: 20,
  nozzleWear: 20,
  multiplier: 5,
  minOrder: 10000,
  wholesaleLow: 70,
  wholesaleHigh: 85,
  businessName: '',
  logoDataUri: null,
};

export type Piece = {
  name: string;
  grams: number;
  hours: number;
  qty: number;
  material: Material;
  /** Mezcla de materiales importada (p. ej. PLA + TPU). Se usa solo si suma los mismos gramos que `grams`. */
  mix?: { material: Material; grams: number }[];
};

/** Costo del material por unidad, respetando una mezcla importada si sigue vigente. */
export function materialCost(p: Piece, s: Settings): number {
  const mixTotal = p.mix?.reduce((a, m) => a + m.grams, 0) ?? 0;
  if (p.mix && p.mix.length > 1 && Math.abs(mixTotal - p.grams) < 0.05) {
    return p.mix.reduce((a, m) => a + m.grams * s.pricePerGram[m.material], 0);
  }
  return p.grams * s.pricePerGram[p.material];
}

export type Result =
  | {
      kind: 'retail';
      machineRate: number;
      machineUnit: number;
      materialUnit: number;
      unitCost: number;
      totalCost: number;
      total: number;
      unitPrice: number;
      minApplied: boolean;
      rawTotal: number;
      profit: number;
    }
  | {
      kind: 'wholesale';
      machineRate: number;
      machineUnit: number;
      materialUnit: number;
      unitCost: number;
      totalCost: number;
      low: number;
      high: number;
      unitLow: number;
      unitHigh: number;
    };

export function calculate(p: Piece, s: Settings): Result | null {
  if (!(p.grams > 0) || !(p.hours > 0)) return null;
  const qty = Math.max(1, Math.floor(p.qty || 1));
  const machineRate = s.depreciation + s.electricity + s.nozzleWear;
  const machineUnit = p.hours * machineRate;
  const materialUnit = materialCost(p, s);
  const unitCost = machineUnit + materialUnit;
  const totalCost = unitCost * qty;
  const base = { machineRate, machineUnit, materialUnit, unitCost, totalCost };

  if (qty >= WHOLESALE_FROM) {
    const lo = 1 + s.wholesaleLow / 100;
    const hi = 1 + s.wholesaleHigh / 100;
    return {
      kind: 'wholesale',
      ...base,
      low: Math.round(totalCost * lo),
      high: Math.round(totalCost * hi),
      unitLow: Math.round(unitCost * lo),
      unitHigh: Math.round(unitCost * hi),
    };
  }

  const rawTotal = Math.round(totalCost * s.multiplier);
  const minApplied = s.minOrder > 0 && rawTotal < s.minOrder;
  const total = minApplied ? s.minOrder : rawTotal;
  return {
    kind: 'retail',
    ...base,
    rawTotal,
    minApplied,
    total,
    unitPrice: Math.round(total / qty),
    profit: total - Math.round(totalCost),
  };
}

/** Formato peso chileno: $1.234.567 (sin depender de Intl). */
export function clp(n: number): string {
  const r = Math.round(n);
  const s = Math.abs(r).toString().replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  return (r < 0 ? '-$' : '$') + s;
}

/** Número con coma decimal: 3,5 */
export function num(n: number): string {
  return String(Math.round(n * 100) / 100).replace('.', ',');
}

/** Acepta "3,5" o "3.5" (y "1.000" como mil cuando hay 3 decimales tras un punto). */
export function parseNum(text: string): number {
  const t = text.trim();
  if (!t) return NaN;
  const normalized = /^\d{1,3}(\.\d{3})+$/.test(t) ? t.replace(/\./g, '') : t.replace(',', '.');
  return Number(normalized);
}
