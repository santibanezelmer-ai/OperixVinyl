package cl.calculadora3d.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportersTest {
    private fun zip(files: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (k, v) -> z.putNextEntry(ZipEntry(k)); z.write(v.toByteArray()); z.closeEntry() } }
        return out.toByteArray()
    }

    @Test fun gcodeBambu() {
        val g = parseGcode("; HEADER_BLOCK_START\n; model printing time: 1h 1m 52s; total estimated time: 1h 8m 2s\n; total filament weight [g] : 14.38\n; filament_type = PLA;PETG\n; filament used [g] = 12.00, 2.38\n; printer_model = Bambu Lab A1 mini\n")!!
        assertEquals(4082.0, g.seconds, 0.0)
        assertEquals(14.38, g.grams, 0.0)
        assertEquals(listOf(FilamentUse("PLA", 12.0), FilamentUse("PETG", 2.38)), g.filaments)
        assertEquals("Bambu Lab A1 mini", g.printer)
    }

    @Test fun gcodeOthers() {
        val orca = parseGcode("G1 X1\n; filament used [g] = 8.95\n; total filament used [g] = 8.95\n; estimated printing time (normal mode) = 2h 5m 12s\n; filament_type = PETG\n")!!
        assertEquals(7512.0, orca.seconds, 0.0); assertEquals("PETG", orca.filaments[0].type)
        val prusa = parseGcode("; filament used [g] = 21.37\n; estimated printing time (normal mode) = 1d 2h 3m 4s\n; filament_type = PLA\n")!!
        assertEquals(93784.0, prusa.seconds, 0.0)
        val cura = parseGcode(";FLAVOR:Marlin\n;TIME:5432\n;Filament used: 3.5m\n")!!
        assertEquals(5432.0, cura.seconds, 0.0); assertEquals(10.4, cura.grams, 0.0)
        assertNull(parseGcode("nada"))
    }

    @Test fun threeMf() {
        val slice = """<config><plate><metadata key="index" value="1"/><metadata key="prediction" value="3661"/><metadata key="weight" value="20.50"/><filament id="1" type="PLA" color="#FFFFFF" used_g="20.50" /></plate><plate><metadata key="index" value="2"/><metadata key="prediction" value="1800"/><metadata key="weight" value="9.10"/><filament id="2" type="TPU" used_g="9.10" /></plate></config>"""
        val r = parse3mf(zip(mapOf("Metadata/slice_info.config" to slice, "Metadata/project_settings.config" to """{"printer_model":"Bambu Lab A1"}""", "3D/3dmodel.model" to "<model/>")), "Soporte.3mf")
        assertEquals("Soporte", r.name)
        assertEquals(listOf("all", "plate-1", "plate-2"), r.options.map { it.id })
        assertEquals(5461.0, r.options[0].seconds, 0.0)
        assertEquals("Bambu Lab A1", r.options[1].printer)
        val e = runCatching { parse3mf(zip(mapOf("3D/3dmodel.model" to "x")), "a.3mf") }.exceptionOrNull()
        assertTrue(e?.message!!.contains("no está laminado"))
    }

    @Test fun makerWorld() {
        val l = makerWorldModelUrl("mira https://makerworld.com/es/models/1451728-ultimate-3d#profileId-2201347 ok")!!
        assertEquals("https://makerworld.com/en/models/1451728", l.url); assertEquals("2201347", l.profileId)
        assertNull(makerWorldModelUrl("https://makerworld.com/models/2034465?from=search")!!.profileId)
        val r = parseMakerWorldMessage("""{"ok":true,"title":"T","instances":[{"id":1,"title":"a","prediction":5163,"weight":23,"isDefault":false,"filaments":[{"type":"PLA","usedG":"23"}],"printer":"X2D"},{"id":2,"title":"b","prediction":3540,"weight":15,"isDefault":true,"filaments":[{"type":"PLA","usedG":"15"}],"printer":"A1"}]}""")
        assertEquals(listOf("2", "1"), r.options.map { it.id })
    }

    @Test fun utilidades() {
        assertEquals(Material.PLA, toMaterial("PLA Silk")); assertEquals(Material.PETG, toMaterial("PETG HF"))
        assertEquals(Material.TPU, toMaterial("TPU 95A")); assertNull(toMaterial("ABS"))
        assertEquals("a1mini", matchPrinter("Bambu Lab A1 mini")); assertEquals("p1s", matchPrinter("P1S")); assertNull(matchPrinter("X1C"))
        assertEquals(2110.0, parseDuration("35m 10s"), 0.0)
    }

    @Test fun calculo() {
        val s = Settings()
        val one = calculate(Piece("", 50.0, 3.5, 1, Material.PLA), s)!!
        assertEquals(1784.0, one.unitCost, 1e-9); assertEquals(10000.0, one.total, 0.0); assertTrue(one.minApplied); assertEquals(8216.0, one.profit, 0.0)
        val many = calculate(Piece("", 50.0, 3.5, 12, Material.PLA), s)!!
        assertTrue(many.wholesale); assertEquals(36394.0, many.low, 0.0); assertEquals(39605.0, many.high, 0.0)
        val mix = calculate(Piece("", 20.0, 1.0, 1, Material.PLA, listOf(MixPart(Material.PLA, 15.0), MixPart(Material.TPU, 5.0))), s)!!
        assertEquals(440.0, mix.materialUnit, 1e-9)
        assertEquals("$1.234.567", clp(1234567.0)); assertEquals("-$50", clp(-50.0)); assertEquals("$999", clp(999.0))
        assertEquals("3,5", num(3.5)); assertEquals("14,38", num(14.38)); assertEquals("2", num(2.0))
        assertEquals(3.5, parseNum("3,5"), 0.0); assertEquals(1000.0, parseNum("1.000"), 0.0); assertTrue(parseNum("").isNaN())
    }

    @Test fun monedas() {
        assertEquals("$1.234.567", money(1234567.0, currencyOf("CLP")))
        assertEquals("R$ 1.234,50", money(1234.5, currencyOf("BRL")))
        assertEquals("S/ 1,234.50", money(1234.5, currencyOf("PEN")))
        assertEquals("$1.234,57", money(1234.567, currencyOf("ARS")))
        assertEquals("₲ 15.000", money(14999.6, currencyOf("PYG")))
        assertEquals("\$U 0,05", money(0.05, currencyOf("UYU")))
        assertEquals("-R$ 2,68", money(-2.675, currencyOf("BRL")))
        assertEquals("CLP", currencyOf("XXX").code)
    }

    @Test fun calculoConDecimales() {
        // Brasil: R$ 0,10/g, máquina R$ 1,20/h, 50 g y 3,5 h → costo 4,20 + 5,00 = 9,20; × 5 = 46,00 (sin mínimo)
        val s = Settings(currency = "BRL", pricePerGram = mapOf(Material.PLA to 0.10, Material.PETG to 0.12, Material.TPU to 0.15),
            depreciation = 1.0, electricity = 0.1, nozzleWear = 0.1, minOrder = 0.0)
        val r = calculate(Piece("", 50.0, 3.5, 3, Material.PLA), s)!!
        assertEquals(27.6, r.totalCost, 1e-9)
        assertEquals(138.0, r.total, 1e-9)
        assertEquals(46.0, r.unitPrice, 1e-9)
        val w = calculate(Piece("", 50.0, 3.5, 11, Material.PLA), s)!!
        assertEquals(172.04, w.low, 1e-9) // 101,20 × 1,70
    }

    @Test fun presupuestoTexto() {
        val s = Settings(currency = "PEN", businessName = "Taller", taxId = "20123456789", phone = "+51 999", validityDays = 0, notes = "50 % de anticipo")
        val t = quoteText(Quote(Piece("Soporte", 10.0, 1.0, 2, Material.PETG), 12.5, 25.0, "Ana", s))
        assertTrue(t.startsWith("Presupuesto — Taller\nRUC: 20123456789\n+51 999\n"))
        assertTrue(t.contains("Cliente: Ana\nPieza: Soporte\nMaterial: PETG\nCantidad: 2\nPrecio por unidad: S/ 12.50\nTotal: S/ 25.00 (PEN)"))
        assertTrue(!t.contains("Válido") && t.endsWith("50 % de anticipo"))
    }
}
