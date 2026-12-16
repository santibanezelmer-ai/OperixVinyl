import * as Print from 'expo-print';
import * as Sharing from 'expo-sharing';
import { Linking } from 'react-native';
import { Piece, clp } from './calc';

export type Quote = {
  piece: Piece;
  unitPrice: number;
  total: number;
  businessName: string;
  logoDataUri: string | null;
};

function esc(s: string) {
  return s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);
}

function today() {
  const d = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${p(d.getDate())}-${p(d.getMonth() + 1)}-${d.getFullYear()}`;
}

/** Texto para el cliente: no incluye costos ni margen. */
export function quoteText(q: Quote): string {
  const lines = [
    q.businessName ? `Cotización — ${q.businessName}` : 'Cotización de impresión 3D',
    '',
    q.piece.name ? `Pieza: ${q.piece.name}` : null,
    `Material: ${q.piece.material}`,
    `Cantidad: ${q.piece.qty}`,
    `Precio por unidad: ${clp(q.unitPrice)}`,
    `Total: ${clp(q.total)}`,
    '',
    `Fecha: ${today()}`,
  ];
  return lines.filter((l) => l !== null).join('\n');
}

export async function sendWhatsApp(q: Quote) {
  const url = `https://wa.me/?text=${encodeURIComponent(quoteText(q))}`;
  await Linking.openURL(url);
}

export async function exportPdf(q: Quote) {
  const name = q.businessName ? esc(q.businessName) : 'Cotización de impresión 3D';
  const html = `<!DOCTYPE html><html><head><meta charset="utf-8" />
<style>
  body { font-family: -apple-system, Roboto, Helvetica, Arial, sans-serif; color:#111827; padding:40px; }
  header { display:flex; align-items:center; gap:16px; border-bottom:2px solid #1d4ed8; padding-bottom:16px; }
  header img { max-height:64px; max-width:160px; object-fit:contain; }
  h1 { font-size:22px; margin:0; }
  .sub { color:#6b7280; font-size:13px; margin-top:4px; }
  table { width:100%; border-collapse:collapse; margin-top:28px; font-size:14px; }
  th, td { text-align:left; padding:10px 8px; border-bottom:1px solid #e5e7eb; }
  th { color:#6b7280; font-weight:600; font-size:12px; text-transform:uppercase; }
  td.r, th.r { text-align:right; }
  .total { margin-top:24px; text-align:right; font-size:20px; font-weight:700; color:#1d4ed8; }
  footer { margin-top:48px; color:#9ca3af; font-size:11px; }
</style></head><body>
<header>
  ${q.logoDataUri ? `<img src="${q.logoDataUri}" />` : ''}
  <div><h1>${name}</h1><div class="sub">Cotización · ${today()}</div></div>
</header>
<table>
  <tr><th>Pieza</th><th>Material</th><th class="r">Cantidad</th><th class="r">Precio unitario</th><th class="r">Subtotal</th></tr>
  <tr><td>${esc(q.piece.name || 'Impresión 3D')}</td><td>${q.piece.material}</td>
      <td class="r">${q.piece.qty}</td><td class="r">${clp(q.unitPrice)}</td><td class="r">${clp(q.total)}</td></tr>
</table>
<div class="total">Total: ${clp(q.total)}</div>
<footer>Valores en pesos chilenos.</footer>
</body></html>`;

  const { uri } = await Print.printToFileAsync({ html });
  if (await Sharing.isAvailableAsync()) {
    await Sharing.shareAsync(uri, { mimeType: 'application/pdf', UTI: 'com.adobe.pdf', dialogTitle: 'Compartir cotización' });
  } else {
    await Print.printAsync({ uri });
  }
}
