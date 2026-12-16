package com.gemini.krakenbot.frontend

import com.gemini.krakenbot.model.Asset
import com.gemini.krakenbot.view.util.CssClass
import com.gemini.krakenbot.view.util.HtmlEvents
import com.gemini.krakenbot.view.util.RecentActivityText
import io.kotest.core.spec.IsolationMode
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.*
import org.w3c.dom.events.Event
import kotlin.js.Date

class DashboardTest : StringSpec() {
    override fun isolationMode() = IsolationMode.InstancePerTest

    private fun activity(id: String, time: Double, outcome: String = "NO_TRADE", actions: List<String> = emptyList()) =
        RecentActivityItem(id, time, "LIVE", outcome, actions)

    private fun activityDom(source: String, items: List<RecentActivityItem> = emptyList()): HTMLElement {
        document.getElementById(RecentActivityText.FEED_ID)?.let { existing ->
            existing.parentNode?.removeChild(existing)
        }
        val root = document.createElement("div") as HTMLElement
        root.id = RecentActivityText.FEED_ID
        root.setAttribute(RecentActivityText.SOURCE_ID_ATTRIBUTE, source)
        root.setAttribute(RecentActivityText.FILTER_ATTRIBUTE, RecentActivityText.FILTER_VALUE_ALL)
        root.setAttribute(RecentActivityText.VISIBLE_COUNT_ATTRIBUTE, RecentActivityText.PAGE_SIZE)
        listOf(
            RecentActivityText.FILTER_VALUE_ALL,
            RecentActivityText.FILTER_VALUE_ORDERS,
            RecentActivityText.FILTER_VALUE_PROBLEMS,
        ).forEach { filter ->
            val button = document.createElement("button") as HTMLButtonElement
            button.setAttribute(RecentActivityText.FILTER_ATTRIBUTE, filter)
            root.appendChild(button)
        }
        val search = document.createElement("input") as HTMLInputElement
        search.id = RecentActivityText.SEARCH_ID
        root.appendChild(search)
        val count = document.createElement("div") as HTMLElement
        count.id = RecentActivityText.RESULT_COUNT_ID
        root.appendChild(count)
        val groups = document.createElement("div") as HTMLElement
        groups.id = RecentActivityText.GROUPS_ID
        items.forEach { item ->
            val row = document.createElement("details") as HTMLElement
            row.className = CssClass.Activity.Cycle.value
            row.setAttribute(RecentActivityText.CYCLE_ID_ATTRIBUTE, item.cycleId)
            row.setAttribute(RecentActivityText.OCCURRED_AT_ATTRIBUTE, item.occurredAt.toString())
            row.setAttribute(RecentActivityText.MODE_ATTRIBUTE, item.mode)
            row.setAttribute(RecentActivityText.OUTCOME_ATTRIBUTE, item.outcome ?: "RECORDED")
            item.actions.forEach { action ->
                val actionNode = document.createElement("div") as HTMLElement
                actionNode.setAttribute(RecentActivityText.ACTION_ATTRIBUTE, action)
                val text = document.createElement("span") as HTMLElement
                text.className = CssClass.Activity.ItemText.value
                text.textContent = action
                actionNode.appendChild(text)
                row.appendChild(actionNode)
            }
            groups.appendChild(row)
        }
        root.appendChild(groups)
        val showOlder = document.createElement("button") as HTMLButtonElement
        showOlder.id = RecentActivityText.SHOW_OLDER_ID
        root.appendChild(showOlder)
        document.body!!.appendChild(root)
        return root
    }

    private fun removeActivityDom(root: HTMLElement) {
        root.parentNode?.removeChild(root)
    }

    init {
        "activity search combines case insensitive actions and outcomes with filters" {
            val items = listOf(
                activity("btc", 3.0, "ORDERS_ATTEMPTED", listOf("BUY BTC")),
                activity("warning", 2.0, "PROBLEM", listOf("WARNING: BTC delayed")),
                activity("eth", 1.0, "ORDERS_ATTEMPTED", listOf("SELL ETH")),
            )
            filterRecentActivityItems(items, "orders", "bTc").map { it.cycleId } shouldBe listOf("btc")
            filterRecentActivityItems(items, "problems", "btc").map { it.cycleId } shouldBe listOf("warning")
            filterRecentActivityItems(items, "all", "orders attempted").map { it.cycleId } shouldBe
                listOf("btc", "eth")
            filterRecentActivityItems(items, "orders", "missing") shouldBe emptyList()
        }

        "finds a retained cycle by ID before paging and respects the selected filter" {
            resetRecentActivityClientState()
            registerDashboardGlobals()
            val id = "ada120ef-94be-4036-9029-611e55f9b23c"
            val rows = (1..25).map { activity("newer-$it", it.toDouble()) } + activity(id, 0.0, "PROBLEM")
            val root = activityDom("cycle-search", rows)
            try {
                restoreRecentActivityState()
                root.querySelector("details[data-cycle-id='$id']") shouldBe null
                val input = root.querySelector("#dashboard-activity-search") as HTMLInputElement
                input.value = " ADA120EF "
                input.dispatchEvent(Event("input", EventInit(bubbles = true)))
                root.querySelector("details")?.getAttribute("data-cycle-id") shouldBe id
                filterRecentActivityItems(rows, "problems", id).single().cycleId shouldBe id
                filterRecentActivityItems(rows, "orders", id) shouldBe emptyList()
                filterRecentActivityItems(rows, "all", "ADA") shouldBe emptyList()
            } finally {
                removeActivityDom(root)
            }
        }

        "search matches the displayed local date and time without treating amounts as timestamps" {
            val rows = listOf(
                activity("early", Date(2026, 0, 7, 9, 41, 12).getTime()),
                activity("late", Date(2026, 0, 8, 10, 41, 45).getTime()),
            )
            filterRecentActivityItems(rows, "all", "09:41").single().cycleId shouldBe "early"
            filterRecentActivityItems(rows, "all", "2026-01-08").single().cycleId shouldBe "late"
            filterRecentActivityItems(rows, "all", "41") shouldBe emptyList()
        }

        "search and expansion survive swaps and reset with a new source" {
            resetRecentActivityClientState()
            registerDashboardGlobals()
            val rows = listOf(activity("btc", 1.0, "ORDERS_ATTEMPTED", listOf("BUY BTC")))
            var root = activityDom("account-a", rows)
            restoreRecentActivityState()
            (root.querySelector("button[data-activity-filter='orders']") as HTMLButtonElement).click()
            val input = root.querySelector("#dashboard-activity-search") as HTMLInputElement
            input.value = "btc"
            input.dispatchEvent(Event("input", EventInit(bubbles = true)))
            root.textContent shouldContain "1 matching cycle"
            captureRecentActivityState()
            removeActivityDom(root)
            root = activityDom("account-a", rows)
            restoreRecentActivityState()
            (root.querySelector("#dashboard-activity-search") as HTMLInputElement).value shouldBe "btc"
            recentActivityUiState.filter shouldBe "orders"
            recentActivityUiState.expandedCycleIds.contains("btc").shouldBeTrue()
            val restoredInput = root.querySelector("#dashboard-activity-search") as HTMLInputElement
            restoredInput.value = "missing"
            restoredInput.dispatchEvent(Event("input", EventInit(bubbles = true)))
            root.textContent shouldContain "No cycles match this filter or search."
            root.textContent shouldContain "0 matching cycles"
            removeActivityDom(root)
            root = activityDom("account-b", listOf(activity("eth", 2.0)))
            restoreRecentActivityState()
            (root.querySelector("#dashboard-activity-search") as HTMLInputElement).value shouldBe ""
            recentActivityUiState.filter shouldBe "all"
            recentActivityUiState.expandedCycleIds.contains("btc").shouldBeFalse()
            removeActivityDom(root)
        }

        "paging remains expanded when filtering searching and swapping" {
            resetRecentActivityClientState()
            registerDashboardGlobals()
            val rows = (0 until 35).map { activity("cycle-$it", it.toDouble(), "ORDERS_ATTEMPTED", listOf("BUY BTC")) }
            var root = activityDom("paging-source", rows)
            restoreRecentActivityState()
            val older = root.querySelector("#dashboard-activity-show-older") as HTMLButtonElement
            older.hidden.shouldBeFalse()
            older.click()
            older.hidden.shouldBeTrue()
            (root.querySelector("button[data-activity-filter='orders']") as HTMLButtonElement).click()
            val search = root.querySelector("#dashboard-activity-search") as HTMLInputElement
            search.value = "btc"
            search.dispatchEvent(Event("input", EventInit(bubbles = true)))
            recentActivityUiState.visibleCount shouldBe 40
            root.querySelectorAll("details[data-cycle-id]").length shouldBe 35
            captureRecentActivityState()
            removeActivityDom(root)
            root = activityDom("paging-source")
            restoreRecentActivityState()
            root.querySelectorAll("details[data-cycle-id]").length shouldBe 35
            (root.querySelector("#dashboard-activity-show-older") as HTMLButtonElement).hidden.shouldBeTrue()
            removeActivityDom(root)
        }

        "activity search restores focus and selection only when it held focus during the swap" {
            resetRecentActivityClientState()
            registerDashboardGlobals()
            var root = activityDom("focus-source", listOf(activity("btc", 1.0, actions = listOf("BUY BTC"))))
            restoreRecentActivityState()
            val search = root.querySelector("#dashboard-activity-search") as HTMLInputElement
            search.value = "bitcoin"
            search.dispatchEvent(Event("input", EventInit(bubbles = true)))
            search.focus()
            search.setSelectionRange(1, 4)
            captureRecentActivityState()
            removeActivityDom(root)
            root = activityDom("focus-source")
            restoreRecentActivityState()
            val restored = root.querySelector("#dashboard-activity-search") as HTMLInputElement
            (document.activeElement == restored).shouldBeTrue()
            restored.selectionStart shouldBe 1
            restored.selectionEnd shouldBe 4
            val unrelated = document.createElement("button") as HTMLButtonElement
            document.body!!.appendChild(unrelated)
            unrelated.dispatchEvent(Event("htmx:afterSettle", EventInit(bubbles = true)))
            restored.setSelectionRange(7, 7)
            root.dispatchEvent(Event("htmx:afterSettle", EventInit(bubbles = true)))
            unrelated.parentNode?.removeChild(unrelated)
            restored.selectionStart shouldBe 1
            restored.selectionEnd shouldBe 4

            val other = document.createElement("input") as HTMLInputElement
            document.body!!.appendChild(other)
            restoreRecentActivityState()
            other.focus()
            root.dispatchEvent(Event("htmx:afterSettle", EventInit(bubbles = true)))
            (document.activeElement == other).shouldBeTrue()
            captureRecentActivityState()
            removeActivityDom(root)
            root = activityDom("focus-source")
            restoreRecentActivityState()
            root.dispatchEvent(Event("htmx:afterSettle", EventInit(bubbles = true)))
            (document.activeElement == other).shouldBeTrue()
            other.parentNode?.removeChild(other)
            removeActivityDom(root)
        }

        "intent drafts follow matching IDs across dashboard swaps" {
            val root = document.createElement("div") as HTMLElement
            document.body!!.appendChild(root)
            fun markup(id: String) = """<form data-intent-id="$id">
                <select name="state"><option value="CONFIRMED">confirmed</option><option value="REJECTED">rejected</option></select>
                <input name="orderTxid"><input name="evidence">
            </form>"""
            try {
                root.innerHTML = markup("1") + markup("2")
                val form = root.querySelector("form[data-intent-id='1']")!!
                (form.querySelector("select") as HTMLSelectElement).value = "REJECTED"
                (form.querySelector("input[name=orderTxid]") as HTMLInputElement).value = "tx-1"
                val evidence = form.querySelector("input[name=evidence]") as HTMLInputElement
                evidence.value = "checked"
                evidence.focus()
                evidence.setSelectionRange(1, 4)
                val detail = js("({})")
                detail.target = root
                detail.xhr = js("({})")
                val event = document.createEvent("CustomEvent")
                event.asDynamic().initCustomEvent("htmx:beforeSwap", true, true, detail)
                captureIntentDrafts(event)
                val unrelatedDetail = js("({})")
                unrelatedDetail.target = root
                unrelatedDetail.xhr = js("({})")
                val unrelated = document.createEvent("CustomEvent")
                unrelated.asDynamic().initCustomEvent("htmx:afterSwap", true, true, unrelatedDetail)
                restoreIntentDrafts(unrelated)
                unrelatedDetail.xhr = detail.xhr
                unrelatedDetail.target = document.body
                restoreIntentDrafts(unrelated)
                root.innerHTML = markup("2") + markup("1") + markup("3")
                restoreIntentDrafts(event)
                val restored = root.querySelector("form[data-intent-id='1']")!!
                (restored.querySelector("select") as HTMLSelectElement).value shouldBe "REJECTED"
                (restored.querySelector("input[name=orderTxid]") as HTMLInputElement).value shouldBe "tx-1"
                val restoredEvidence = restored.querySelector("input[name=evidence]") as HTMLInputElement
                restoredEvidence.value shouldBe "checked"
                (document.activeElement == restoredEvidence).shouldBeTrue()
                restoredEvidence.selectionStart shouldBe 1
                restoredEvidence.selectionEnd shouldBe 4
                (root.querySelector("form[data-intent-id='3'] input[name=evidence]") as HTMLInputElement).value shouldBe
                    ""
            } finally {
                root.remove()
            }
        }

        "recent activity defaults to 20 newest cycles and shows 20 older per click" {
            resetRecentActivityClientState()
            registerDashboardGlobals()
            val items = (0 until 35).map { index ->
                when {
                    index % 6 == 0 -> activity(
                        "cycle-$index",
                        index.toDouble(),
                        "PROBLEM",
                        listOf("ERROR: failed $index"),
                    )

                    index % 3 == 0 -> activity("cycle-$index", index.toDouble(), "ORDERS_ATTEMPTED", listOf("BUY BTC"))

                    else -> activity("cycle-$index", index.toDouble(), actions = listOf("check $index"))
                }
            }
            val root = activityDom("source-35")
            recentActivityUiState = RecentActivityUiState(
                sourceId = "source-35",
                items = mergeRecentActivityItems(emptyList(), items),
            )

            restoreRecentActivityState()
            var groups = root.querySelector("#${RecentActivityText.GROUPS_ID}")!!
            groups.querySelectorAll("details").length shouldBe 20
            (groups.querySelector("details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}]") as HTMLElement)
                .getAttribute(RecentActivityText.CYCLE_ID_ATTRIBUTE) shouldBe "cycle-34"

            val showOlder = root.querySelector("#${RecentActivityText.SHOW_OLDER_ID}") as HTMLButtonElement
            showOlder.hidden.shouldBeFalse()
            showOlder.click()
            showOlder.hidden.shouldBeTrue()
            groups = root.querySelector("#${RecentActivityText.GROUPS_ID}")!!
            groups.querySelectorAll("details").length shouldBe 35
            recentActivityUiState.visibleCount shouldBe 40
            removeActivityDom(root)
        }

        "recent activity merging caps 130 cycles at 120 distinct IDs" {
            val items = (0 until 130).map { activity("cycle-$it", it.toDouble()) }

            val merged = mergeRecentActivityItems(emptyList(), items)

            merged.size shouldBe 120
            merged.first().cycleId shouldBe "cycle-129"
            merged.last().cycleId shouldBe "cycle-10"
        }

        "activity swaps discard expansion state for evicted cycles" {
            resetRecentActivityClientState()
            val items = (0 until 120).map { activity("cycle-$it", it.toDouble()) }
            recentActivityUiState = RecentActivityUiState(
                sourceId = "bounded-source",
                items = items,
                expandedCycleIds = mutableSetOf("cycle-0", "cycle-119"),
            )
            val root = activityDom(
                "bounded-source",
                listOf(activity("cycle-120", 120.0)),
            )
            try {
                restoreRecentActivityState()
                recentActivityUiState.expandedCycleIds shouldBe setOf("cycle-119")
                recentActivityUiState.items.size shouldBe 120
            } finally {
                removeActivityDom(root)
                resetRecentActivityClientState()
            }
        }

        "older orders survive routine cycles and each retention class is bounded" {
            val order = activity("order", 0.0, "RECORDED", listOf("[DRY RUN] SELL BTC"))
            val routine = (1..130).map { activity("routine-$it", it.toDouble()) }
            val merged = mergeRecentActivityItems(listOf(order), routine)
            merged.size shouldBe 121
            filterRecentActivityItems(merged, RecentActivityText.FILTER_VALUE_ORDERS).map { it.cycleId } shouldBe
                listOf("order")
            val problems = (1..120).map {
                activity("problem-$it", 200.0 + it, "RECORDED", listOf("WARNING: issue"))
            }
            val bounded = mergeRecentActivityItems(merged, problems)
            bounded.size shouldBe 240
            bounded.any { it.cycleId == "order" } shouldBe false
            val updated = activity("problem-120", 400.0, "NO_TRADE")
            mergeRecentActivityItems(bounded, listOf(updated)).count { it.cycleId == "problem-120" } shouldBe 1
        }

        "fresh page restores an older order after many routine cycles" {
            resetRecentActivityClientState()
            val order = activity("older-order", 0.0, "ORDERS_ATTEMPTED", listOf("BUY BTC"))
            val items = (1..120).map { activity("routine-$it", it.toDouble()) } + order
            val root = activityDom("fresh-source", items)
            try {
                restoreRecentActivityState()
                filterRecentActivityItems(recentActivityUiState.items, RecentActivityText.FILTER_VALUE_ORDERS)
                    .map { it.cycleId } shouldBe listOf("older-order")
            } finally {
                removeActivityDom(root)
                resetRecentActivityClientState()
            }
        }

        "recent activity filters before applying the 20-cycle limit" {
            val newestNoTrades = (0 until 20).map { activity("check-$it", 100.0 - it) }
            val olderOrders = (0 until 15).map {
                activity("order-$it", 80.0 - it, "ORDERS_ATTEMPTED", listOf("BUY BTC"))
            }
            val items = mergeRecentActivityItems(emptyList(), newestNoTrades + olderOrders)

            val filtered = filterRecentActivityItems(items, RecentActivityText.FILTER_VALUE_ORDERS)
            filtered.take(20).map { it.cycleId } shouldBe olderOrders.sortedByDescending { it.occurredAt }
                .map { it.cycleId }
        }

        "problem filter retains older warning and error cycles ahead of newer healthy cycles" {
            val newestHealthy = (0 until 20).map { activity("healthy-$it", 100.0 - it) }
            val olderProblems = listOf(
                activity("warning-cycle", 70.0, "RECORDED", listOf("WARNING: delayed")),
                activity("error-cycle", 69.0, "PROBLEM", listOf("ERROR: rejected")),
            )

            val filtered = filterRecentActivityItems(
                newestHealthy + olderProblems,
                RecentActivityText.FILTER_VALUE_PROBLEMS,
            )

            filtered.map { it.cycleId } shouldBe listOf("warning-cycle", "error-cycle")
        }

        "current activity renders simulator orders and recorded outcomes" {
            resetRecentActivityClientState()
            val timestamp = Date.parse("2026-10-11T12:00:00Z")
            val root = activityDom(
                "source-current",
                listOf(
                    RecentActivityItem(
                        cycleId = "simulated-cycle",
                        occurredAt = timestamp + 1_000.0,
                        mode = "SIMULATION",
                        outcome = "DRY_RUN_PLAN",
                        actions = listOf("[DRY RUN] SELL ETH"),
                    ),
                    RecentActivityItem(
                        cycleId = "recorded-cycle",
                        occurredAt = timestamp,
                        mode = "LIVE",
                        outcome = null,
                        actions = emptyList(),
                    ),
                ),
            )

            restoreRecentActivityState()

            root.textContent shouldContain "SIMULATION"
            root.textContent shouldContain "Dry-run plan"
            root.textContent shouldContain "SELL"
            root.textContent shouldContain "Recorded activity"
            root.textContent shouldContain "LIVE TRADING"
            val simulated = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='simulated-cycle']",
            ) as HTMLElement
            (simulated.asDynamic().open as Boolean).shouldBeTrue()
            val recorded = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='recorded-cycle']",
            ) as HTMLElement
            (recorded.asDynamic().open as Boolean).shouldBeFalse()
            removeActivityDom(root)
        }

        "recent activity expands the latest meaningful record and leaves empty no-trade rows closed" {
            resetRecentActivityClientState()
            val root = activityDom(
                "source-activity",
                listOf(
                    activity("empty-no-trade", 2.0),
                    activity("completed-orders", 1.5, "ORDERS_ATTEMPTED"),
                    activity("completed-check", 1.0, actions = listOf("Completed balance check")),
                ),
            )
            val malformed = document.createElement("details") as HTMLElement
            malformed.setAttribute(RecentActivityText.CYCLE_ID_ATTRIBUTE, "invalid-timestamp")
            malformed.setAttribute(RecentActivityText.OCCURRED_AT_ATTRIBUTE, "not-a-timestamp")
            root.querySelector("#${RecentActivityText.GROUPS_ID}")!!.appendChild(malformed)

            restoreRecentActivityState()

            recentActivityUiState.items.none { it.cycleId == "invalid-timestamp" }.shouldBeTrue()
            val meaningfulOrder = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='completed-orders']",
            ) as HTMLElement
            (meaningfulOrder.asDynamic().open as Boolean).shouldBeTrue()
            val noTrade = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='empty-no-trade']",
            ) as HTMLElement
            (noTrade.asDynamic().open as Boolean).shouldBeFalse()
            removeActivityDom(root)
        }

        "new activity expands after a swap without reopening a collapsed record" {
            resetRecentActivityClientState()
            val oldActivity = activity("old-cycle", 1.0, "ORDERS_ATTEMPTED", listOf("BUY BTC"))
            var root = activityDom("source-updates", listOf(oldActivity))
            restoreRecentActivityState()
            val oldRow = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='old-cycle']",
            ) as HTMLElement
            oldRow.asDynamic().open = false
            oldRow.dispatchEvent(Event("toggle"))
            captureRecentActivityState()

            removeActivityDom(root)
            root = activityDom(
                "source-updates",
                listOf(
                    oldActivity,
                    activity("new-trade", 2.0, "ORDERS_ATTEMPTED", listOf("SELL ETH")),
                    activity("new-no-trade", 3.0),
                ),
            )
            restoreRecentActivityState()

            val restoredOld = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='old-cycle']",
            ) as HTMLElement
            (restoredOld.asDynamic().open as Boolean).shouldBeFalse()
            restoredOld.asDynamic().open = true
            restoredOld.dispatchEvent(Event("toggle"))
            recentActivityUiState.expandedCycleIds.contains("old-cycle").shouldBeTrue()
            restoredOld.asDynamic().open = false
            restoredOld.dispatchEvent(Event("toggle"))
            recentActivityUiState.expandedCycleIds.contains("old-cycle").shouldBeFalse()
            val newTrade = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='new-trade']",
            ) as HTMLElement
            (newTrade.asDynamic().open as Boolean).shouldBeTrue()
            val newNoTrade = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='new-no-trade']",
            ) as HTMLElement
            (newNoTrade.asDynamic().open as Boolean).shouldBeFalse()
            removeActivityDom(root)
        }

        "dashboard age refresh handles missing time and updates a present freshness badge" {
            val age = document.createElement("span") as HTMLElement
            age.className = CssClass.DataAge.Value.value
            document.body!!.appendChild(age)

            updateAge()

            val time = document.createElement("time") as HTMLElement
            time.className = CssClass.DataAge.Time.value
            time.setAttribute("data-epoch", Date.now().toString())
            document.body!!.appendChild(time)
            val badge = document.createElement("span") as HTMLElement
            badge.className = CssClass.StatusCard.Badge.value
            document.body!!.appendChild(badge)

            updateAge()

            time.textContent.isNullOrBlank().shouldBeFalse()
            badge.textContent shouldBe "STREAM"
            badge.classList.contains("live").shouldBeTrue()
            badge.parentNode?.removeChild(badge)
            updateAge()
            age.parentNode?.removeChild(age)
            time.parentNode?.removeChild(time)
        }

        "activity state capture keeps its current filter and page when swap metadata is absent" {
            resetRecentActivityClientState()
            val root = activityDom("source-metadata")
            recentActivityUiState.sourceId = "source-metadata"
            recentActivityUiState.filter = RecentActivityText.FILTER_VALUE_ORDERS
            recentActivityUiState.visibleCount = 40
            root.removeAttribute(RecentActivityText.FILTER_ATTRIBUTE)
            root.removeAttribute(RecentActivityText.VISIBLE_COUNT_ATTRIBUTE)

            captureRecentActivityState()

            recentActivityUiState.filter shouldBe RecentActivityText.FILTER_VALUE_ORDERS
            recentActivityUiState.visibleCount shouldBe 40
            removeActivityDom(root)
        }

        "source changes discard prior account activity before merging new rows" {
            resetRecentActivityClientState()
            recentActivityUiState = RecentActivityUiState(
                sourceId = "account-a",
                items = listOf(activity("private-cycle", 1.0)),
                expandedCycleIds = mutableSetOf("private-cycle"),
            )
            val root = activityDom("account-b", listOf(activity("account-b-cycle", 2.0)))

            captureRecentActivityState()

            recentActivityUiState.items.map { it.cycleId } shouldBe listOf("account-b-cycle")
            recentActivityUiState.expandedCycleIds shouldBe emptySet()
            removeActivityDom(root)
        }

        "filter page expansion and scroll survive three dashboard swaps" {
            resetRecentActivityClientState()
            registerDashboardGlobals()
            val source = "source-stable"
            val rows = (0 until 35).map { activity("cycle-$it", it.toDouble(), "ORDERS_ATTEMPTED", listOf("BUY BTC")) }
            var root = activityDom(source, rows)
            recentActivityUiState = RecentActivityUiState(
                sourceId = source,
                items = rows,
                filter = RecentActivityText.FILTER_VALUE_ALL,
            )
            restoreRecentActivityState()
            (root.querySelector("button[${RecentActivityText.FILTER_ATTRIBUTE}='orders']") as HTMLButtonElement).click()
            (root.querySelector("#${RecentActivityText.SHOW_OLDER_ID}") as HTMLButtonElement).click()
            val expanded = root.querySelector(
                "details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='cycle-10']",
            ) as HTMLElement
            expanded.asDynamic().open = true
            val spacer = document.createElement("div") as HTMLElement
            spacer.style.height = "2000px"
            document.body!!.appendChild(spacer)
            window.scrollTo(0.0, 35.0)
            recentActivityUiState.pageScrollY = window.scrollY

            repeat(3) { index ->
                document.dispatchEvent(Event(HtmlEvents.HTMX_BEFORE_SWAP))
                removeActivityDom(root)
                root = activityDom(source, listOf(activity("cycle-new-$index", 100.0 + index, "NO_TRADE")))
                document.dispatchEvent(Event(HtmlEvents.HTMX_AFTER_SWAP))
                recentActivityUiState.filter shouldBe RecentActivityText.FILTER_VALUE_ORDERS
                recentActivityUiState.visibleCount shouldBe 40
                recentActivityUiState.expandedCycleIds.contains("cycle-10").shouldBeTrue()
                window.scrollY shouldBe 35.0
                val restored = root.querySelector("details[${RecentActivityText.CYCLE_ID_ATTRIBUTE}='cycle-10']")!!
                (restored.asDynamic().open as Boolean).shouldBeTrue()
            }
            removeActivityDom(root)
            spacer.parentNode?.removeChild(spacer)
        }

        "empty filtered activity shows an empty state and hides older paging" {
            resetRecentActivityClientState()
            val root = activityDom("source-empty", listOf(activity("healthy-cycle", 1.0)))
            recentActivityUiState.sourceId = "source-empty"
            recentActivityUiState.filter = RecentActivityText.FILTER_VALUE_PROBLEMS
            recentActivityUiState.items = listOf(activity("healthy-cycle", 1.0))

            restoreRecentActivityState()

            root.textContent shouldContain RecentActivityText.EMPTY_FILTER
            (root.querySelector("#${RecentActivityText.SHOW_OLDER_ID}") as HTMLButtonElement).hidden.shouldBeTrue()
            registerDashboardGlobals()
            val ignoredButton = document.createElement("button") as HTMLButtonElement
            ignoredButton.id = "unrelated-action"
            root.appendChild(ignoredButton)
            ignoredButton.click()
            recentActivityUiState.filter shouldBe RecentActivityText.FILTER_VALUE_PROBLEMS
            recentActivityUiState.visibleCount shouldBe RecentActivityText.PAGE_SIZE.toInt()
            root.removeChild(ignoredButton)
            root.querySelector("#${RecentActivityText.SHOW_OLDER_ID}")?.let { button ->
                button.parentNode?.removeChild(button)
            }
            restoreRecentActivityState()
            removeActivityDom(root)
        }

        "sortTable orders strings and amounts in both directions" {
            reapplySort()
            val table = document.createElement("table") as HTMLTableElement
            val tbody = document.createElement("tbody") as HTMLTableSectionElement
            table.appendChild(tbody)

            val headerRow = document.createElement("tr") as HTMLTableRowElement
            val th0 = document.createElement("th") as HTMLTableCellElement
            th0.className = "sortable"
            th0.textContent = "Asset"
            headerRow.appendChild(th0)

            val th1 = document.createElement("th") as HTMLTableCellElement
            th1.className = "sortable"
            th1.textContent = "Price"
            headerRow.appendChild(th1)

            val thead = document.createElement("thead") as HTMLTableSectionElement
            thead.appendChild(headerRow)
            table.appendChild(thead)

            val row1 = document.createElement("tr") as HTMLTableRowElement
            row1.className = "hoverable"
            val td1a = document.createElement("td")
            td1a.textContent = Asset.ETH
            val td1b = document.createElement("td")
            td1b.textContent = "$3,000.00"
            row1.appendChild(td1a)
            row1.appendChild(td1b)
            tbody.appendChild(row1)

            val row2 = document.createElement("tr") as HTMLTableRowElement
            row2.className = "hoverable"
            val td2a = document.createElement("td")
            td2a.textContent = Asset.BTC
            val td2b = document.createElement("td")
            td2b.textContent = "$60,000.00"
            row2.appendChild(td2a)
            row2.appendChild(td2b)
            tbody.appendChild(row2)

            sortTable(th0, 0)

            var sortedRows = tbody.querySelectorAll("tr.hoverable")
            (sortedRows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.BTC
            (sortedRows.item(1) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.ETH
            th0.classList.contains("asc").shouldBeTrue()
            th0.getAttribute("data-sort") shouldBe "ascending"
            th1.getAttribute("data-sort") shouldBe "none"

            sortTable(th0, 0)
            sortedRows = tbody.querySelectorAll("tr.hoverable")
            (sortedRows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.ETH
            th0.classList.contains("desc").shouldBeTrue()
            th0.getAttribute("data-sort") shouldBe "descending"

            sortTable(th1, 1)
            sortedRows = tbody.querySelectorAll("tr.hoverable")
            (sortedRows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.ETH
            th1.classList.contains("asc").shouldBeTrue()
            th0.getAttribute("data-sort") shouldBe "none"
            th1.getAttribute("data-sort") shouldBe "ascending"
            document.body!!.appendChild(table)
            reapplySort()
            table.parentNode?.removeChild(table)

            val incompleteTable = document.createElement("table") as HTMLTableElement
            val incompleteHeader = document.createElement("th") as HTMLElement
            incompleteHeader.className = "sortable"
            incompleteTable.appendChild(incompleteHeader)
            document.body!!.appendChild(incompleteTable)
            sortTable(incompleteHeader, 0)
            incompleteTable.parentNode?.removeChild(incompleteTable)
        }

        "sortTable parses comma-formatted Price and Value cells numerically" {
            val table = document.createElement("table") as HTMLTableElement
            val thead = document.createElement("thead") as HTMLTableSectionElement
            val headerRow = document.createElement("tr") as HTMLTableRowElement
            val headers = listOf("Asset", "Price", "Value").map { label ->
                (document.createElement("th") as HTMLTableCellElement).apply {
                    className = "sortable"
                    textContent = label
                }
            }
            headers.forEach { headerRow.appendChild(it) }
            thead.appendChild(headerRow)
            table.appendChild(thead)

            val tbody = document.createElement("tbody") as HTMLTableSectionElement
            fun addRow(asset: String, price: String, value: String) {
                val row = document.createElement("tr") as HTMLTableRowElement
                row.className = "hoverable"
                listOf(asset, price, value).forEach { text ->
                    row.appendChild(document.createElement("td").apply { textContent = text })
                }
                tbody.appendChild(row)
            }
            addRow(Asset.ETH, "$3,000.00", "$12,000.00")
            addRow(Asset.BTC, "$60,000.00", "$8,000.00")
            // Non-breaking-space thousands separator on the Value cell: Number("50\u00A0000.00")
            // is NaN, so the comma-only cleanup leaves SOL sorting as 0.0; the whitespace-aware
            // regex strips the NBSP and recovers 50000.0, which must place SOL first on a value
            // sort. Without the fix, SOL would sort as 0.0 and the assertion below would fail.
            addRow(Asset.SOL, "$3,000.00", "$50\u00A0000.00")
            table.appendChild(tbody)
            document.body!!.appendChild(table)

            try {
                sortTable(headers[1], 1, "asc")
                (tbody.rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.ETH
                sortTable(headers[1], 1, "desc")
                (tbody.rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.BTC

                sortTable(headers[2], 2, "asc")
                (tbody.rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.BTC
                sortTable(headers[2], 2, "desc")
                (tbody.rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe Asset.SOL
            } finally {
                document.body!!.removeChild(table)
            }
        }

        "updateAge displays fresh and stale data" {
            val offsetTime = Date.now() - 10000.0
            val container = document.createElement("div") as HTMLDivElement
            container.innerHTML = TestDomBuilders.dataAgeDom(offsetTime.toString())
            document.body!!.appendChild(container)

            try {
                val ageVal =
                    document.getElementsByClassName("data-age-value")[0] as HTMLSpanElement
                val ageTime =
                    document.getElementsByClassName("data-age-time")[0] as HTMLSpanElement
                val badge =
                    document.getElementsByClassName("status-badge")[0] as HTMLElement

                updateAge()
                ageVal.textContent shouldBe "10s ago"
                // Fresh (< STALE_THRESHOLD_SECONDS): Utility.Live CSS — chip text is STREAM, not trading mode.
                badge.classList.contains("live").shouldBeTrue()

                val staleTime = Date.now() - 100000.0
                ageTime.setAttribute("data-epoch", staleTime.toString())
                updateAge()
                ageVal.textContent shouldBe "100s ago"
                badge.classList.contains("delayed").shouldBeTrue()
            } finally {
                document.body!!.removeChild(container)
            }
        }

        "reapplySort preserves the active sort direction" {
            val container = document.createElement("div")
            container.innerHTML =
                """
                <table>
                    <thead>
                        <tr>
                            <th class="sortable">C0</th><th class="sortable">C1</th>
                            <th class="sortable">C2</th><th class="sortable">C3</th><th class="sortable">C4</th>
                            <th class="sortable">Target</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr class="hoverable">
                            <td>A</td><td>1</td><td>2</td><td>3</td><td>4</td><td data-sort-value="70">70%</td>
                        </tr>
                        <tr class="hoverable">
                            <td>B</td><td>1</td><td>2</td><td>3</td><td>4</td><td data-sort-value="30">30%</td>
                        </tr>
                    </tbody>
                </table>
                """.trimIndent()
            document.body!!.appendChild(container)
            try {
                val headers = container.querySelectorAll("th.sortable")
                val targetHeader = headers.item(5) as HTMLElement

                sortTable(targetHeader, 5, "asc")

                var rows = container.querySelectorAll("tbody tr")
                rows.item(0)!!.textContent!!.shouldContain("B")

                sortTable(targetHeader, 5, "desc")
                rows = container.querySelectorAll("tbody tr")
                rows.item(0)!!.textContent!!.shouldContain("A")

                val tbody = container.querySelector("tbody")!!
                tbody.appendChild(rows.item(0)!!)
                container.querySelector("tbody tr")!!.textContent!!.shouldContain("B")
                reapplySort()
                rows = container.querySelectorAll("tbody tr")
                rows.item(0)!!.textContent!!.shouldContain("A")
            } finally {
                document.body!!.removeChild(container)
            }
        }

        "updateAge handles missing elements and stale/fresh states" {
            val container = document.createElement("div")
            container.innerHTML = TestDomBuilders.dataAgeDom()
            document.body!!.appendChild(container)
            try {
                updateAge()
                val ageVal = document.getElementsByClassName("data-age-value")[0] as HTMLSpanElement
                ageVal.textContent shouldBe ""

                val recentTime = Date.now() - 5000
                val timeEl = document.getElementsByClassName("data-age-time")[0] as HTMLSpanElement
                timeEl.setAttribute("data-epoch", recentTime.toString())
                updateAge()
                ageVal.textContent shouldBe "5s ago"
                val badge = document.getElementsByClassName("status-badge")[0] as HTMLElement
                badge.classList.contains("live").shouldBeTrue()
                badge.classList.contains("delayed").shouldBeFalse()

                // Past STALE_THRESHOLD_SECONDS (90): Utility.Live/Delayed CSS only — chip text is STREAM/STALE.
                val staleTime = Date.now() - 95000
                timeEl.setAttribute("data-epoch", staleTime.toString())
                updateAge()
                ageVal.textContent shouldBe "95s ago"
                badge.classList.contains("delayed").shouldBeTrue()
                badge.classList.contains("live").shouldBeFalse()

                val amTime = Date(2023, 0, 1, 9, 30, 0).getTime()
                timeEl.setAttribute("data-epoch", amTime.toString())
                updateAge()
                timeEl.textContent shouldBe "09:30:00 AM"

                val pmTime = Date(2023, 0, 1, 15, 30, 0).getTime()
                timeEl.setAttribute("data-epoch", pmTime.toString())
                updateAge()
                timeEl.textContent shouldBe "03:30:00 PM"

                val noonTime = Date(2023, 0, 1, 12, 30, 0).getTime()
                timeEl.setAttribute("data-epoch", noonTime.toString())
                updateAge()
                timeEl.textContent shouldBe "12:30:00 PM"

                val badgeContainer = document.createElement("div")
                badgeContainer.innerHTML = TestDomBuilders.dataAgeDom("0")
                document.body!!.appendChild(badgeContainer)
                try {
                    updateAge()
                } finally {
                    document.body!!.removeChild(badgeContainer)
                }
            } finally {
                document.body!!.removeChild(container)
            }
        }

        "reapplySort and sortTable handle edge cases" {
            val container = document.createElement("div")
            container.innerHTML = TestDomBuilders.sortableTableDom()
            document.body!!.appendChild(container)
            try {
                val noHeadersContainer = document.createElement("div")
                noHeadersContainer.innerHTML = TestDomBuilders.emptyTableDom()
                document.body!!.appendChild(noHeadersContainer)
                try {
                    reapplySort()
                } finally {
                    document.body!!.removeChild(noHeadersContainer)
                }

                val fakeHeader = document.createElement("th") as HTMLElement
                fakeHeader.className = "sortable"
                sortTable(fakeHeader, 0)

                val sortableClass = "sortable"
                val header0 =
                    document.getElementsByClassName(sortableClass)[0] as HTMLTableCellElement
                val header1 =
                    document.getElementsByClassName(sortableClass)[1] as HTMLTableCellElement

                sortTable(header0, 0)
                var rows = container.querySelectorAll("tbody tr")
                // "10" < "5" lexicographically
                (rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe "A"

                sortTable(header0, 0, "desc")
                rows = container.querySelectorAll("tbody tr")
                // "5" > "10" lexicographically
                (rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe "C"

                sortTable(header1, 1)
                rows = container.querySelectorAll("tbody tr")
                (rows.item(0) as HTMLTableRowElement).cells.item(1)?.textContent shouldBe "D"

                sortTable(header1, 1, "desc")
                rows = container.querySelectorAll("tbody tr")
                (rows.item(0) as HTMLTableRowElement).cells.item(1)?.textContent shouldBe "B"

                val row2 = document.createElement("tr")
                row2.className = "hoverable"
                val td2a = document.createElement("td")
                td2a.textContent = "Apple"
                val td2b = document.createElement("td")
                td2b.textContent = "Banana"
                row2.appendChild(td2a)
                row2.appendChild(td2b)
                container.querySelector("tbody")!!.appendChild(row2)

                sortTable(header0, 0)
                rows = container.querySelectorAll("tbody tr")
            } finally {
                document.body!!.removeChild(container)
            }
        }

        "sortTable tolerates out-of-range columns" {
            val container = document.createElement("div")
            container.innerHTML = TestDomBuilders.sortableTableDom()
            document.body!!.appendChild(container)
            try {
                val header0 =
                    container.querySelector("th.sortable") as HTMLTableCellElement

                // Column index 5 is out of range (only two columns): must not throw and must leave rows in place.
                sortTable(header0, 5)
                var rows = container.querySelectorAll("tbody tr")
                (rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe "A"
                (rows.item(1) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe "C"

                // A real sort on the populated column still reorders correctly.
                sortTable(header0, 0, "desc")
                rows = container.querySelectorAll("tbody tr")
                (rows.item(0) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe "C"
                (rows.item(1) as HTMLTableRowElement).cells.item(0)?.textContent shouldBe "A"
            } finally {
                document.body!!.removeChild(container)
            }
        }
    }
}
