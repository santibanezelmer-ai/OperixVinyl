package cl.calculadora3d.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlotterStoreTest {
    @Test fun guardaYLeeTodo() {
        val s = PlotterSettings(
            categories = DEFAULT_PLOTTER_CATEGORIES.map { if (it.id == "vinilo") it.copy(factor = 2.75) else it },
            materials = listOf(PlotterMaterial("m1", "Vinilo Oracal 651", "vinilo", "Oracal", "Negro", 30.0, 500.0, 6990.0,
                "Proveedor X", "01-12-2026", "Mate")),
            machines = DEFAULT_PLOTTERS + PlotterMachine("x", "Mi plotter", 60.0, null, 1000.0, 150.0, "nota"),
            electricityPerJob = 30.0, pressPerJob = 5.0, otherPerJob = 1.0, laborPerJob = 1000.0, laborPerHour = 2500.0,
            marginPct = 40.0, minOrder = 3000.0, spacingCm = 0.3, rollMarginCm = 0.8, defaultWastePct = 5.0,
        )
        assertEquals(s, plotterFromJson(plotterToJson(s)))
    }

    @Test fun medidasDesconocidasSiguenVacias() {
        val back = plotterFromJson(plotterToJson(PlotterSettings()))
        val c4 = back.machine("cameo4")!!
        assertNull(c4.cutWidthCm); assertNull(c4.maxMediaWidthCm); assertNull(c4.maxCutLengthCm)
        assertEquals(29.5, back.machine("cameo5")!!.cutWidthCm!!, 0.0)
    }

    @Test fun sinDatosODañadoUsaValoresPorDefecto() {
        assertEquals(PlotterSettings(), plotterFromJson(null))
        assertEquals(PlotterSettings(), plotterFromJson("{no es json"))
    }

    @Test fun textoDelPresupuestoPlotterSinCostos() {
        val q = Quote(null, 1965.0, 39300.0, "Ana", Settings(validityDays = 0), java.util.Date(1_765_886_400_000L),
            PlotterQuoteInfo("Poleras curso", "Logo frontal", 20, listOf(PlotterQuoteLine("Vinilo textil", "Blanco", 20.0, 15.0, 1))))
        assertEquals("""Presupuesto de corte en plotter

Cliente: Ana
Trabajo: corte en plotter
Producto: Poleras curso
Descripción: Logo frontal
Material: Vinilo textil, Blanco
Medidas: 20 × 15 cm
Cantidad: 20
Precio por unidad: ${'$'}1.965
Total: ${'$'}39.300 (CLP)

Fecha: 16-12-2025""", quoteText(q))
    }
}
