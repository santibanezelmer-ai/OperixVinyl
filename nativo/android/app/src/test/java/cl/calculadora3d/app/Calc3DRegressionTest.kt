package cl.calculadora3d.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

/**
 * Regresión de impresión 3D: compara el motor (calculate) y el texto del presupuesto con una
 * "foto" tomada ANTES de agregar el plotter (src/test/resources/calc3d-golden.txt).
 * Si este test falla, cambió un resultado de impresión 3D.
 */
class Calc3DRegressionTest {
    companion object {
        fun snapshot(): String {
            val settingsList = listOf(
                "CLP defecto" to Settings(),
                "PEN con decimales" to Settings(currency = "PEN", pricePerGram = mapOf(Material.PLA to 0.085, Material.PETG to 0.1, Material.TPU to 0.15),
                    depreciation = 0.75, electricity = 0.12, nozzleWear = 0.08, multiplier = 3.5, minOrder = 25.0, wholesaleLow = 40.0, wholesaleHigh = 60.0),
                "ARS sin minimo" to Settings(currency = "ARS", multiplier = 2.75, minOrder = 0.0, depreciation = 97.0, wholesaleLow = 55.5, wholesaleHigh = 90.0),
            )
            val pieces = listOf(
                Piece("", 50.0, 3.5, 1, Material.PLA),
                Piece("chica", 10.0, 0.5, 1, Material.PETG),
                Piece("serie", 120.0, 8.0, 5, Material.TPU),
                Piece("limite", 50.0, 3.5, 10, Material.PLA),
                Piece("mayorista", 50.0, 3.5, 11, Material.PLA),
                Piece("mayorista2", 33.3, 2.25, 25, Material.PETG),
                Piece("mezcla", 14.38, 1.13, 2, Material.PLA, listOf(MixPart(Material.PLA, 12.0), MixPart(Material.TPU, 2.38))),
                Piece("mezcla vencida", 20.0, 1.0, 1, Material.PLA, listOf(MixPart(Material.PLA, 12.0), MixPart(Material.TPU, 2.38))),
                Piece("cero gramos", 0.0, 2.0, 1, Material.PLA),
                Piece("cero horas", 10.0, 0.0, 1, Material.PLA),
                Piece("cantidad 0", 10.0, 1.0, 0, Material.PLA),
            )
            val sb = StringBuilder()
            for ((sn, s) in settingsList) for (p in pieces) sb.append("$sn | ${p.name} | ${calculate(p, s)}\n")
            // Texto del presupuesto 3D (fecha fija)
            val biz = Settings(businessName = "Taller Prueba", taxId = "76.123.456-7", phone = "+56 9 1111 2222", email = "a@b.cl",
                address = "Valdivia", validityDays = 15, notes = "50 % de anticipo.")
            val date = Date(1_765_886_400_000L) // 16-12-2025 12:00 UTC
            sb.append(quoteText(Quote(Piece("Soporte", 50.0, 3.5, 1, Material.PLA), 10000.0, 10000.0, "María", biz, date))).append("\n---\n")
            sb.append(quoteText(Quote(Piece("", 50.0, 3.5, 12, Material.PETG), 2667.0, 32000.0, "", Settings(validityDays = 0), date))).append("\n")
            return sb.toString()
        }
    }

    @Test fun igualQueAntes() {
        val golden = javaClass.classLoader!!.getResource("calc3d-golden.txt")!!.readText()
        assertEquals(golden, snapshot())
    }
}
