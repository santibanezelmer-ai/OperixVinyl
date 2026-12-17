package cl.calculadora3d.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoraLogicTest {
    private var seq = 0
    private val ids: () -> String = { "id-${++seq}" }
    private val t0 = 1_765_886_400_000L // 16-12-2025
    private val s = Settings(businessName = "Taller Uno", taxId = "76.123.456-7", validityDays = 15)

    private fun item(total: Double, cost: Double = total / 2, process: Process = Process.PRINT3D, uses: List<MaterialUse> = emptyList()) =
        QuoteItem(ids(), process, "Pieza", unitPrice = total, total = total, cost = cost, uses = uses)

    private fun filament(d: NexoraData, cat: String, grams: Double): Pair<NexoraData, String> {
        val it = StockItem(ids(), StockKind.FILAMENT, cat, "$cat negro", initial = grams, price = 20000.0, lowStock = 200.0)
        return saveStock(d, it, t0, ids).data to it.id
    }

    // ---------- Persistencia y migraciones ----------

    @Test fun roundTripKeepsEverything() {
        var d = NexoraData(businessCountry = "MX")
        d = saveClient(d, Client("c1", "Ana Pérez", ClientKind.COMPANY, "RFC123", "+52 55 1234 5678"), t0).data
        d = addItemToDraft(d, s, item(1000.0, uses = listOf(MaterialUse(StockKind.FILAMENT, "PLA", "PLA", 50.0))), "AAAA", t0, ids).data
        d = setClientOnDraft(d, d.activeDraftId!!, d.client("c1"), t0).data
        val (d2, sid) = filament(d, "PLA", 1000.0)
        val back = dataFromJson(JSONObject(dataToJson(d2).toString()))
        assertEquals(dataToJson(d2).toString(), dataToJson(back).toString())
        assertEquals("Ana Pérez", back.quotes[0].clientName)
        assertEquals(1000.0, back.available(sid), 1e-9)
        assertEquals("AAAA", back.logos[back.quotes[0].business.logoRef])
    }

    @Test fun documentWithoutSchemaIsVersion1AndNewerIsRejected() {
        assertEquals(0, dataFromJson(JSONObject("{\"clients\":[]}")).clients.size)
        try { dataFromJson(JSONObject("{\"schema\":99}")); throw AssertionError("debía fallar") } catch (e: DataException) {
            assertTrue(e.message!!.contains("más nueva"))
        }
    }

    @Test fun legacyMigrationKeepsCatalogAndDerivesCountry() {
        val p = PlotterSettings(materials = listOf(PlotterMaterial("m1", "Vinilo Oracal", "vinilo", "Oracal", "Negro", 30.0, 500.0, 9000.0)))
        val d = dataFromLegacy(Settings(currency = "PEN"), p, t0, ids)
        assertEquals("PE", d.businessCountry)
        assertEquals("m1", d.stock.single().id) // mismo id que el catálogo de costos
        assertEquals(500.0, d.available("m1"), 1e-9)
        assertEquals(StockKind.PLOTTER, d.stock.single().kind)
        assertEquals("EC", dataFromLegacy(Settings(currency = "USD"), PlotterSettings(), t0, ids).businessCountry)
    }

    // ---------- Clientes ----------

    @Test fun duplicateClientsAreDetected() {
        val d = saveClient(NexoraData(), Client("c1", "María  González", phone = "+56 9 8765 4321", taxId = "12.345.678-9"), t0).data
        assertNotNull(findDuplicateClient(d, "maría gonzález", "", ""))
        assertNotNull(findDuplicateClient(d, "Otra", "987654321", ""))
        assertNotNull(findDuplicateClient(d, "Otra", "", "123456789"))
        assertNull(findDuplicateClient(d, "Otra", "", "", null))
        assertNull(findDuplicateClient(d, "María González", "", "", exceptId = "c1"))
        assertEquals(1, searchClients(d, "8765").size)
        assertEquals(1, searchClients(d, "gonz").size)
        assertFalse(saveClient(d, Client("c2", " "), t0).error == null)
    }

    // ---------- Presupuestos ----------

    @Test fun draftCollectsItemsAndNumbersAreCorrelative() {
        var d = addItemToDraft(NexoraData(), s, item(1000.0), null, t0, ids).data
        d = addItemToDraft(d, s, item(500.0, process = Process.PLOTTER), null, t0, ids).data
        val q = d.activeDraft!!
        assertEquals(1, q.number); assertEquals("P-0001", q.code)
        assertEquals(1500.0, q.total, 1e-9)
        assertEquals("Mixto (3D + plotter)", q.typeLabel)
        d = setQuoteStatus(d, q.id, QuoteStatus.SENT, s, null, t0).data
        assertNull(d.activeDraft)
        d = addItemToDraft(d, s, item(10.0), null, t0, ids).data
        assertEquals(2, d.activeDraft!!.number)
    }

    @Test fun issuedQuoteKeepsOriginalAmountsAndBusinessData() {
        var d = addItemToDraft(NexoraData(), s, item(1000.0), null, t0, ids).data
        val id = d.activeDraftId!!
        d = setQuoteStatus(d, id, QuoteStatus.SENT, s, null, t0).data
        val changed = s.copy(businessName = "Otro nombre", taxId = "1-9", validityDays = 30)
        d = setQuoteStatus(d, id, QuoteStatus.ACCEPTED, changed, null, t0 + 1000).data
        val q = d.quote(id)!!
        assertEquals("Taller Uno", q.business.name)
        assertEquals("RUT", q.business.taxLabel)
        assertEquals(15, q.business.validityDays)
        assertEquals(1000.0, q.total, 1e-9)
        assertFalse(removeItem(d, id, q.items[0].id, t0).error == null) // emitido: no se edita
        assertFalse(setQuoteStatus(d, id, QuoteStatus.DRAFT, s, null, t0).error == null)
    }

    @Test fun sentQuoteExpiresAfterValidity() {
        var d = addItemToDraft(NexoraData(), s, item(1000.0), null, t0, ids).data
        val id = d.activeDraftId!!
        d = setQuoteStatus(d, id, QuoteStatus.SENT, s, null, t0).data
        assertEquals(QuoteStatus.SENT, d.quote(id)!!.effectiveStatus(t0 + 14 * DAY_MS))
        assertEquals(QuoteStatus.EXPIRED, d.quote(id)!!.effectiveStatus(t0 + 16 * DAY_MS))
        assertEquals(1, filterQuotes(d, QuoteFilter(status = QuoteStatus.EXPIRED), t0 + 16 * DAY_MS).size)
    }

    @Test fun cannotMixCurrenciesOrIssueEmpty() {
        var d = addItemToDraft(NexoraData(), s, item(1000.0), null, t0, ids).data
        val op = addItemToDraft(d, s.copy(currency = "USD"), item(5.0), null, t0, ids)
        assertNotNull(op.error)
        val (d2, empty) = newDraft(d, s, null, t0, ids)
        assertNotNull(setQuoteStatus(d2, empty.id, QuoteStatus.SENT, s, null, t0).error)
    }

    @Test fun duplicateAndFilters() {
        var d = saveClient(NexoraData(), Client("c1", "Ana"), t0).data
        d = addItemToDraft(d, s, item(1000.0), null, t0, ids).data
        val id = d.activeDraftId!!
        d = setClientOnDraft(d, id, d.client("c1"), t0).data
        d = setQuoteStatus(d, id, QuoteStatus.REJECTED, s, null, t0).data
        val (op, copyId) = duplicateQuote(d, id, s, null, t0 + 10, ids)
        d = op.data
        val copy = d.quote(copyId)!!
        assertEquals(QuoteStatus.DRAFT, copy.status); assertEquals(2, copy.number); assertEquals("c1", copy.clientId)
        assertTrue(copy.items[0].id != d.quote(id)!!.items[0].id)
        assertEquals(2, filterQuotes(d, QuoteFilter(clientId = "c1"), t0).size)
        assertEquals(1, filterQuotes(d, QuoteFilter(status = QuoteStatus.REJECTED), t0).size)
        assertEquals(1, filterQuotes(d, QuoteFilter(query = "P-0002"), t0).size)
        assertEquals(0, filterQuotes(d, QuoteFilter(from = t0 + 1_000, to = t0 + 2_000), t0).size)
        assertTrue(deleteDraft(d, copyId!!).ok)
        assertNotNull(deleteDraft(d, id).error)
    }

    // ---------- Inventario ----------

    @Test fun inventoryLedgerAdjustmentsAndReversal() {
        var (d, sid) = filament(NexoraData(), "PLA", 1000.0)
        d = addMovement(d, sid, MovementType.CONSUMPTION, 300.0, false, "prueba", t0, ids).data
        d = addMovement(d, sid, MovementType.LOSS, 50.0, false, "enredo", t0, ids).data
        d = addMovement(d, sid, MovementType.ADJUSTMENT, 20.0, true, "pesado", t0, ids).data
        d = addMovement(d, sid, MovementType.RETURN, 30.0, false, "sobrante", t0, ids).data
        assertEquals(700.0, d.available(sid), 1e-9)
        val loss = d.movements.first { it.type == MovementType.LOSS }
        d = reverseMovement(d, loss.id, "", t0, ids).data
        assertEquals(750.0, d.available(sid), 1e-9)
        assertNotNull(reverseMovement(d, loss.id, "", t0, ids).error) // una sola vez
        val rev = d.movements.first { it.type == MovementType.REVERSAL }
        assertNotNull(reverseMovement(d, rev.id, "", t0, ids).error)
        assertNotNull(addMovement(d, sid, MovementType.PURCHASE, 0.0, true, "", t0, ids).error)
    }

    @Test fun negativeStockNeedsConfirmation() {
        val (d, sid) = filament(NexoraData(), "PLA", 100.0)
        val op = addMovement(d, sid, MovementType.CONSUMPTION, 150.0, false, "", t0, ids)
        assertTrue(op.needsConfirm.isNotEmpty())
        assertEquals(d, op.data)
        val forced = addMovement(d, sid, MovementType.CONSUMPTION, 150.0, false, "", t0, ids, allowNegative = true).data
        assertEquals(-50.0, forced.available(sid), 1e-9)
        assertEquals("Negativo", stockStatus(forced, forced.stockItem(sid)!!))
    }

    @Test fun lowStockAndPlotterCosts() {
        var (d, sid) = filament(NexoraData(), "PLA", 1000.0)
        assertTrue(lowStockItems(d).isEmpty())
        d = addMovement(d, sid, MovementType.CONSUMPTION, 850.0, false, "", t0, ids).data
        assertEquals(listOf(sid), lowStockItems(d).map { it.id })
        val roll = StockItem("r", StockKind.PLOTTER, "vinilo", "Vinilo", initial = 500.0, widthCm = 30.0, price = 9000.0)
        assertEquals(18.0, roll.costPerUnit, 1e-9)
        assertEquals(1800.0, roll.costPerMeter, 1e-9)
        assertEquals(0.6, roll.costPerCm2, 1e-9)
        assertNotNull(saveStock(d, roll.copy(id = "r2", widthCm = 0.0), t0, ids).error)
        // Editar no cambia el saldo: solo los movimientos lo hacen
        val edited = saveStock(d, d.stockItem(sid)!!.copy(initial = 5000.0, color = "Rojo"), t0, ids).data
        assertEquals(d.available(sid), edited.available(sid), 1e-9)
        assertEquals(1000.0, edited.stockItem(sid)!!.initial, 1e-9)
    }

    // ---------- Órdenes ----------

    private fun acceptedQuote(d0: NexoraData, uses: List<MaterialUse>): Pair<NexoraData, String> {
        var d = addItemToDraft(d0, s, item(10000.0, 4000.0, uses = uses), null, t0, ids).data
        val id = d.activeDraftId!!
        d = setQuoteStatus(d, id, QuoteStatus.SENT, s, null, t0).data
        d = setQuoteStatus(d, id, QuoteStatus.ACCEPTED, s, null, t0).data
        return d to id
    }

    @Test fun orderOnlyFromAcceptedQuoteAndOnce() {
        var d = addItemToDraft(NexoraData(), s, item(10.0), null, t0, ids).data
        val draftId = d.activeDraftId!!
        assertNotNull(createOrder(d, draftId, null, t0, ids).first.error)
        val (d2, qid) = acceptedQuote(d, emptyList())
        val (op, oid) = createOrder(d2, qid, t0 + 5 * DAY_MS, t0, ids)
        d = op.data
        assertEquals("OT-0001", d.order(oid)!!.code)
        assertEquals(oid, d.quote(qid)!!.orderId)
        assertNotNull(createOrder(d, qid, null, t0, ids).first.error)
        assertNotNull(setQuoteStatus(d, qid, QuoteStatus.REJECTED, s, null, t0).error)
    }

    @Test fun productionConsumesOnceAndCancelReturnsMaterial() {
        val (d0, sid) = filament(NexoraData(), "PLA", 1000.0)
        val (d1, qid) = acceptedQuote(d0, listOf(MaterialUse(StockKind.FILAMENT, "PLA", "PLA", 120.0)))
        var (op, oid) = createOrder(d1, qid, null, t0, ids)
        var d = op.data
        val plan = planConsumption(d, oid!!)
        assertEquals(sid, plan.single().stockId)
        d = setOrderStatus(d, oid, OrderStatus.IN_PRODUCTION, t0, ids, plan).data
        assertEquals(880.0, d.available(sid), 1e-9)
        d = setOrderStatus(d, oid, OrderStatus.PAUSED, t0, ids).data
        d = setOrderStatus(d, oid, OrderStatus.IN_PRODUCTION, t0, ids, planConsumption(d, oid)).data
        assertEquals(880.0, d.available(sid), 1e-9) // no descuenta dos veces
        assertNotNull(setOrderStatus(d, oid, OrderStatus.DELIVERED, t0, ids).error) // primero terminar
        d = setOrderStatus(d, oid, OrderStatus.CANCELLED, t0, ids, returnStock = true).data
        assertEquals(1000.0, d.available(sid), 1e-9)
        assertFalse(d.order(oid)!!.stockApplied)
        assertNotNull(setOrderStatus(d, oid, OrderStatus.IN_PRODUCTION, t0, ids).error) // cancelada es final
    }

    @Test fun productionWithoutStockAsksConfirmation() {
        val (d0, _) = filament(NexoraData(), "PETG", 50.0)
        val (d1, qid) = acceptedQuote(d0, listOf(MaterialUse(StockKind.FILAMENT, "PETG", "PETG", 120.0)))
        val (op, oid) = createOrder(d1, qid, null, t0, ids)
        val plan = planConsumption(op.data, oid!!)
        val res = setOrderStatus(op.data, oid, OrderStatus.IN_PRODUCTION, t0, ids, plan)
        assertTrue(res.needsConfirm.isNotEmpty())
        assertEquals(OrderStatus.PENDING, res.data.order(oid)!!.status)
    }

    @Test fun doneDeliveredAndPaidAreSeparate() {
        val (d1, qid) = acceptedQuote(NexoraData(), emptyList())
        val (op, oid) = createOrder(d1, qid, null, t0, ids)
        var d = setOrderStatus(op.data, oid!!, OrderStatus.IN_PRODUCTION, t0, ids).data
        d = setOrderStatus(d, oid, OrderStatus.DONE, t0 + DAY_MS, ids).data
        val o = d.order(oid)!!
        assertNotNull(o.finishedAt); assertNull(o.deliveredAt); assertEquals(0.0, o.paidAmount, 0.0)
        d = registerPayment(d, oid, 4000.0, t0).data
        assertNotNull(registerPayment(d, oid, 7000.0, t0).error)
        d = registerPayment(d, oid, 6000.0, t0).data
        assertTrue(d.order(oid)!!.fullyPaid)
        assertEquals(OrderStatus.DONE, d.order(oid)!!.status)
    }

    // ---------- Panel ----------

    @Test fun summarySeparatesQuotedAcceptedProducedAndCollected() {
        val (d1, qid) = acceptedQuote(NexoraData(), emptyList())
        var d = addItemToDraft(d1, s, item(3000.0, process = Process.PLOTTER), null, t0, ids).data
        d = setQuoteStatus(d, d.activeDraftId!!, QuoteStatus.SENT, s, null, t0).data
        d = addItemToDraft(d, s.copy(currency = "USD"), item(50.0), null, t0, ids).data
        d = setQuoteStatus(d, d.activeDraftId!!, QuoteStatus.SENT, s.copy(currency = "USD"), null, t0).data
        val (op, oid) = createOrder(d, qid, null, t0, ids)
        d = setOrderStatus(op.data, oid!!, OrderStatus.IN_PRODUCTION, t0, ids).data
        d = setOrderStatus(d, oid, OrderStatus.DONE, t0, ids).data
        d = registerPayment(d, oid, 2500.0, t0).data
        val m = summarize(d, monthPeriod(t0), "CLP")
        assertEquals(3, m.issued)
        assertEquals(13000.0, m.quoted, 1e-9) // sin los USD
        assertEquals(1, m.otherCurrency)
        assertEquals(1, m.accepted); assertEquals(10000.0, m.acceptedAmount, 1e-9); assertEquals(6000.0, m.acceptedProfit, 1e-9)
        assertEquals(10000.0, m.produced, 1e-9); assertEquals(0.0, m.delivered, 0.0); assertEquals(2500.0, m.collected, 1e-9)
        assertEquals(10000.0, m.by3d, 1e-9); assertEquals(3000.0, m.byPlotter, 1e-9)
        assertEquals(0, summarize(d, monthPeriod(t0, -1), "CLP").issued)
        assertTrue(quotesCsv(d, t0) { "16-12-2025" }.lines().size == 4)
    }

    // ---------- Monedas y países ----------

    @Test fun currenciesAndCountries() {
        val mxn = currencyOf("MXN")
        assertEquals("MXN", mxn.code)
        assertEquals("$1,234.50", money(1234.5, mxn))
        assertEquals("$1.234,50", money(1234.5, currencyOf("USD"))) // USD con los separadores ya existentes
        assertEquals(listOf("MXN"), searchCurrencies("mexic").map { it.code })
        assertTrue(searchCurrencies("dolar").any { it.code == "USD" })
        assertEquals("RFC", countryOf("MX").taxIdLabel)
        assertEquals("CL", countryOf("ZZ").code)
        assertEquals(listOf("MX"), searchCountries("mexico").map { it.code })
        // Negocio chileno cotizando en USD: la identificación sigue siendo RUT
        var d = NexoraData(businessCountry = "CL")
        d = addItemToDraft(d, s.copy(currency = "USD"), item(25.0), null, t0, ids).data
        d = setQuoteStatus(d, d.activeDraftId!!, QuoteStatus.SENT, s.copy(currency = "USD"), null, t0).data
        assertEquals("USD", d.quotes[0].currency)
        assertEquals("RUT", d.quotes[0].business.taxLabel)
    }

    // ---------- Respaldo ----------

    @Test fun backupValidatesChecksumAndReferences() {
        val (d0, _) = filament(NexoraData(), "PLA", 1000.0)
        val (d, _) = acceptedQuote(d0, emptyList())
        val text = makeBackup(d, LegacyPrefs("{\"currency\":\"CLP\"}", null), t0)
        val ok = checkBackup(text)
        assertTrue(ok.errors.toString(), ok.ok)
        assertEquals(dataToJson(d).toString(), dataToJson(ok.content!!.data).toString())
        assertEquals("{\"currency\":\"CLP\"}", ok.content!!.legacy.settings3d)
        assertNull(ok.content!!.legacy.plotter)
        val tampered = text.replace("PLA negro", "PLA blanco")
        assertFalse(checkBackup(tampered).ok)
        assertFalse(checkBackup("hola").ok)
        assertFalse(checkBackup("{\"format\":\"otro\"}").ok)
        val broken = d.copy(movements = d.movements + StockMovement("x", "no-existe", MovementType.LOSS, -1.0, t0))
        assertFalse(checkBackup(makeBackup(broken, LegacyPrefs(null, null), t0)).ok)
        val badSeq = d.copy(quoteSeq = 0)
        assertTrue(integrity(badSeq).first.isNotEmpty())
    }
}
