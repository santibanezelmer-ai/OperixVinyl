import { zipSync, strToU8 } from 'fflate';
import { parse3mf, parseGcode, makerWorldModelUrl, parseMakerWorldMessage, toMaterial, matchPrinter, parseDuration } from '../src/importers';
const bambu = `; HEADER_BLOCK_START\n; BambuStudio 02.03.01\n; model printing time: 1h 1m 52s; total estimated time: 1h 8m 2s\n; total layer number: 120\n; total filament length [mm] : 4821.33\n; total filament weight [g] : 14.38\n; filament_type = PLA;PETG\n; filament used [g] = 12.00, 2.38\n; printer_model = Bambu Lab A1 mini\n`;
console.log('bambu', parseGcode(bambu));
const orca = `G1 X1\n; filament used [mm] = 3000.12\n; filament used [g] = 8.95\n; total filament used [g] = 8.95\n; estimated printing time (normal mode) = 2h 5m 12s\n; filament_type = PETG\n`;
console.log('orca', parseGcode(orca));
const prusa = `; filament used [g] = 21.37\n; estimated printing time (normal mode) = 1d 2h 3m 4s\n; filament_type = PLA\n`;
console.log('prusa', parseGcode(prusa));
console.log('cura', parseGcode(`;FLAVOR:Marlin\n;TIME:5432\n;Filament used: 3.5m\n`));
const slice = `<?xml version="1.0" encoding="UTF-8"?>\n<config>\n  <header>\n    <header_item key="X-BBL-Client-Type" value="slicer"/>\n  </header>\n  <plate>\n    <metadata key="index" value="1"/>\n    <metadata key="printer_model_id" value="N2S"/>\n    <metadata key="prediction" value="3661"/>\n    <metadata key="weight" value="20.50"/>\n    <filament id="1" tray_info_idx="GFA00" type="PLA" color="#FFFFFF" used_m="6.5" used_g="20.50" />\n  </plate>\n  <plate>\n    <metadata key="index" value="2"/>\n    <metadata key="prediction" value="1800"/>\n    <metadata key="weight" value="9.10"/>\n    <filament id="2" type="TPU" color="#000000" used_m="2.9" used_g="9.10" />\n  </plate>\n</config>`;
const z = zipSync({ 'Metadata/slice_info.config': strToU8(slice), 'Metadata/project_settings.config': strToU8(JSON.stringify({printer_model:'Bambu Lab A1'})), '3D/3dmodel.model': strToU8('<model/>') });
console.log(JSON.stringify(parse3mf(z, 'Soporte.3mf'), null, 0));
try { parse3mf(zipSync({'3D/3dmodel.model': strToU8('x')}), 'a.3mf') } catch(e:any) { console.log('unsliced:', e.message) }
console.log(makerWorldModelUrl('mira https://makerworld.com/es/models/1451728-ultimate-3d#profileId-2201347 ok'), makerWorldModelUrl('https://makerworld.com/models/2034465?from=search'));
console.log(toMaterial('PLA Silk'), toMaterial('PETG HF'), toMaterial('TPU 95A'), toMaterial('ABS'), matchPrinter('Bambu Lab A1 mini'), matchPrinter('P1S'), matchPrinter('X1C'), parseDuration('35m 10s'));
console.log(JSON.stringify(parseMakerWorldMessage(JSON.stringify({ok:true,title:'T',instances:[{id:1,title:'a',prediction:5163,weight:23,isDefault:false,filaments:[{type:'PLA',usedG:'23',color:'#161616'}],printer:'X2D'},{id:2,title:'b',prediction:3540,weight:15,isDefault:true,filaments:[{type:'PLA',usedG:'15'}],printer:'A1'}]}))));
