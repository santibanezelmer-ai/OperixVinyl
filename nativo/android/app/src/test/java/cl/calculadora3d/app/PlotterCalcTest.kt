package cl.calculadora3d.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotterCalcTest {
    private val eps = 1e-6

    /** Ajustes como en el Excel: M. Obra 50, Luz 20, Plancha 0, Otros 0, ganancia 50 %. */
    private fun excel(vararg m: PlotterMaterial) = PlotterSettings(materials = m.toList(), spacingCm = 0.5, rollMarginCm = 1.0)

    private fun mat(id: String, cat: String, w: Double, l: Double, price: Double) =
        PlotterMaterial(id, id, cat, widthCm = w, lengthCm = l, price = price)

    private fun job(id: String, w: Double, h: Double, qty: Int = 1, method: PlotterMethod = PlotterMethod.SURFACE, machine: String? = null,
                    waste: Double = 0.0, extras: List<Extra> = emptyList()) =
        PlotterJob(lines = listOf(PlotterLine(id, widthCm = w, heightCm = h)), quantity = qty, method = method, machineId = machine,
            wastePct = waste, extras = extras)

    // ---------- Casos verificados del Excel "Cotizador de Vinil" ----------

    @Test fun excelVinil1() { // hoja "Cotizador de Vinil" C14..C29
        val s = excel(mat("v", "vinilo", 30.0, 30.0, 192.0))
        val r = plotterCalculate(job("v", 30.0, 10.0), s, 2)
        assertEquals(64.0, r.materialTheoretical, eps)            // C21
        assertEquals(192.0, r.materialTotal + r.cutCharge, eps)    // C22 = C21 × 3
        assertEquals(70.0, r.labor + r.operation, eps)             // H18
        assertEquals(131.0, r.profit, eps)                         // C26
        assertEquals(393.0, r.price, eps)                          // C29
    }

    @Test fun excelVinil2() { // C40..C55: 12×350 / (50×100), diseño 30×30
        val r = plotterCalculate(job("v", 30.0, 30.0), excel(mat("v", "vinilo", 50.0, 100.0, 4200.0)), 2)
        assertEquals(756.0, r.materialTheoretical, eps)
        assertEquals(2268.0, r.materialTotal + r.cutCharge, eps)
        assertEquals(1169.0, r.profit, eps)
        assertEquals(3507.0, r.price, eps)
    }

    @Test fun excelVinilTextil() { // hoja "VINIL TEXIL": 225×400 / (51×2500), diseño 20×20
        val r = plotterCalculate(job("t", 20.0, 20.0), excel(mat("t", "vinilo-textil", 51.0, 2500.0, 90000.0)), 2)
        assertEquals(282.35294117647061, r.materialTheoretical, eps)
        assertEquals(847.05882352941182, r.materialTotal + r.cutCharge, eps)
        assertEquals(1375.59, r.price, eps) // Excel 1375.5882… redondeado a 2 decimales
    }

    @Test fun excelCartulinaFactor2() { // hoja "Cartulina": 300 / (21×27), diseño 1,5×4, ×2
        val r = plotterCalculate(job("c", 1.5, 4.0), excel(mat("c", "cartulina", 21.0, 27.0, 300.0)), 2)
        assertEquals(6.3492063492063489, r.materialTotal + r.cutCharge, eps)
        assertEquals(114.52, r.price, eps)
    }

    @Test fun excelEnPesosSinDecimales() {
        val r = plotterCalculate(job("v", 30.0, 10.0), excel(mat("v", "vinilo", 30.0, 30.0, 192.0)), 0)
        assertEquals(393.0, r.price, 0.0)
    }

    // ---------- Catálogo ----------

    @Test fun derivadosDelMaterial() {
        val m = mat("v", "vinilo", 30.0, 500.0, 3000.0)
        assertEquals(15000.0, m.areaCm2, eps)
        assertEquals(0.2, m.pricePerCm2, eps)
        assertEquals(600.0, m.pricePerMeter, eps)
        assertEquals(100.0, m.costFor(500.0), eps)
    }

    @Test fun factorConfigurablePorCategoria() {
        val base = excel(mat("v", "vinilo", 30.0, 30.0, 192.0))
        val s = base.copy(categories = base.categories.map { if (it.id == "vinilo") it.copy(factor = 2.5) else it })
        val r = plotterCalculate(job("v", 30.0, 10.0), s, 2)
        assertEquals(64.0 * 1.5, r.cutCharge, eps)
    }

    // ---------- Superficie vs rollo ----------

    @Test fun superficieUsaAreaTeorica() {
        val r = plotterCalculate(job("v", 10.0, 10.0, qty = 5), excel(mat("v", "vinilo", 30.0, 500.0, 3000.0)), 2)
        assertEquals(100.0, r.materialTheoretical, eps) // 500 cm² × 0,2
        assertEquals(0.0, r.geometricWaste, eps)
        assertNull(r.lines[0].layout)
    }

    @Test fun rolloCuentaElLargoConsumido() {
        val r = plotterCalculate(job("v", 10.0, 10.0, qty = 5, method = PlotterMethod.ROLL), excel(mat("v", "vinilo", 30.0, 500.0, 3000.0)), 2)
        val l = r.lines[0].layout!!
        assertEquals(28.0, l.usableWidthCm, eps)   // 30 − 2 × 1
        assertEquals(2, l.perRow)                  // ⌊(28 + 0,5) / 10,5⌋
        assertEquals(3, l.rows)                    // ⌈5 / 2⌉
        assertEquals(33.0, l.lengthCm, eps)        // 3×10 + 2×0,5 + 2×1
        assertEquals(990.0, l.consumedAreaCm2, eps)
        assertEquals(100.0, r.materialTheoretical, eps)
        assertEquals(98.0, r.geometricWaste, eps)  // 198 − 100
        assertEquals(198.0, r.materialTotal, eps)
    }

    @Test fun rolloGiraSiConsumeMenos() {
        val l = layoutOnRoll(20.0, 8.0, 3, 30.0, null, 0.5, 1.0)!!
        assertTrue(l.rotated)
        assertEquals(3, l.perRow)
        assertEquals(22.0, l.lengthCm, eps)
    }

    @Test fun rolloNoCabe() {
        assertNull(layoutOnRoll(40.0, 40.0, 1, 30.0, null, 0.5, 1.0))
        try {
            plotterCalculate(job("v", 40.0, 40.0, method = PlotterMethod.ROLL), excel(mat("v", "vinilo", 30.0, 500.0, 3000.0)), 2)
            throw AssertionError("debía fallar")
        } catch (e: PlotterError.DoesNotFit) { assertEquals(28.0, e.usable, eps) }
    }

    @Test fun anchoDeCorteDeLaMaquinaLimita() {
        val s = excel(mat("v", "vinilo", 60.0, 500.0, 6000.0))
        val r = plotterCalculate(job("v", 10.0, 10.0, qty = 6, method = PlotterMethod.ROLL, machine = "cameo5"), s, 2)
        assertEquals(27.5, r.lines[0].layout!!.usableWidthCm, eps) // Cameo 5: 29,5 − 2
        assertTrue(r.warnings.any { it.contains("más ancho") })    // 60 cm > 30,5 cm de material
    }

    @Test fun maquinaSinMedidasNoLimita() {
        val s = excel(mat("v", "vinilo", 30.0, 500.0, 3000.0))
        val r = plotterCalculate(job("v", 10.0, 10.0, method = PlotterMethod.ROLL, machine = "cameo4"), s, 2)
        assertEquals(28.0, r.lines[0].layout!!.usableWidthCm, eps)
        assertTrue(r.warnings.isEmpty())
    }

    @Test fun avisoSiElRolloNoAlcanza() {
        val r = plotterCalculate(job("v", 20.0, 20.0, qty = 30, method = PlotterMethod.ROLL), excel(mat("v", "vinilo", 30.0, 100.0, 600.0)), 2)
        assertTrue(r.warnings.any { it.contains("el rollo tiene") })
    }

    // ---------- Desperdicio sin cobros duplicados ----------

    @Test fun desperdicioAdicionalSobreElTeorico() {
        val m = mat("v", "vinilo", 30.0, 500.0, 3000.0)
        val sup = plotterCalculate(job("v", 10.0, 10.0, qty = 5, waste = 10.0), excel(m), 2)
        assertEquals(10.0, sup.extraWaste, eps)
        val rol = plotterCalculate(job("v", 10.0, 10.0, qty = 5, method = PlotterMethod.ROLL, waste = 10.0), excel(m), 2)
        assertEquals(10.0, rol.extraWaste, eps)       // 10 % de 100, no del consumo del rollo
        assertEquals(98.0, rol.geometricWaste, eps)   // independiente del %
        assertEquals(208.0, rol.materialTotal, eps)   // 100 + 98 + 10
    }

    // ---------- Adicionales, mano de obra, operación, mínimo ----------

    @Test fun adicionalesSinMargen() {
        val s = excel(mat("v", "vinilo", 30.0, 30.0, 192.0))
        val a = plotterCalculate(job("v", 30.0, 10.0), s, 2)
        val b = plotterCalculate(job("v", 30.0, 10.0, extras = listOf(Extra("Polera", 3000.0), Extra("Cinta", 200.0))), s, 2)
        assertEquals(a.price + 3200.0, b.price, eps)
        assertEquals(a.profit, b.profit, eps)
        assertEquals(3200.0, b.extras, eps)
    }

    @Test fun manoDeObraYOperacionPorTiempo() {
        val s = excel(mat("v", "vinilo", 30.0, 30.0, 192.0)).let {
            it.copy(laborPerHour = 1000.0, machines = it.machines.map { m -> if (m.id == "cameo5") m.copy(hourlyCost = 300.0) else m })
        }
        val j = job("v", 30.0, 10.0, machine = "cameo5").copy(labor = 500.0, hours = 2.0)
        val r = plotterCalculate(j, s, 2)
        assertEquals(500.0 + 2000.0, r.labor, eps)
        assertEquals(20.0 + 600.0, r.operation, eps)
        assertEquals(64.0 + 500.0 + 2000.0 + 620.0, r.totalCost, eps) // costo real sin cargo de corte
    }

    @Test fun precioMinimoYPrecioUnitario() {
        val s = excel(mat("v", "vinilo", 30.0, 30.0, 192.0)).copy(minOrder = 1000.0)
        // 2 u.: (128 × 3 + 70) × 1,5 = 681 < 1.000
        val r = plotterCalculate(job("v", 30.0, 10.0, qty = 2), s, 0)
        assertTrue(r.minApplied)
        assertEquals(681.0, r.rawPrice, 0.0)
        assertEquals(1000.0, r.price, 0.0)
        assertEquals(500.0, r.unitPrice, 0.0)
        // 4 u.: (256 × 3 + 70) × 1,5 = 1.257 > 1.000
        val sin = plotterCalculate(job("v", 30.0, 10.0, qty = 4), s, 0)
        assertFalse(sin.minApplied)
        assertEquals(1257.0, sin.price, 0.0)
    }

    @Test fun variasLineasSeSuman() {
        val s = excel(mat("a", "vinilo", 30.0, 30.0, 192.0), mat("b", "pvc", 60.0, 140.0, 2000.0))
        val j = PlotterJob(lines = listOf(PlotterLine("a", "negro", 30.0, 10.0), PlotterLine("b", "", 4.0, 5.0)), quantity = 1)
        val r = plotterCalculate(j, s, 2)
        assertEquals(2, r.lines.size)
        assertEquals(64.0 + 4.761904761904762, r.materialTheoretical, eps)
        assertEquals(128.0 + 4.761904761904762, r.cutCharge, eps) // ×3 y ×2
    }

    @Test fun errores() {
        val s = excel(mat("v", "vinilo", 30.0, 30.0, 192.0))
        assertNotNull(runCatching { plotterCalculate(job("x", 10.0, 10.0), s, 2) }.exceptionOrNull() as? PlotterError.MissingMaterial)
        assertNotNull(runCatching { plotterCalculate(job("v", 0.0, 10.0), s, 2) }.exceptionOrNull() as? PlotterError.InvalidSize)
    }
}
