package com.adriantache.antigravitywrapper

import androidx.compose.ui.input.key.Key
import com.adriantache.antigravitywrapper.bridge.AntigravityBridgeScript
import com.adriantache.antigravitywrapper.bridge.AntigravityDownloadScript
import com.adriantache.antigravitywrapper.bridge.BridgeConfig
import com.adriantache.antigravitywrapper.bridge.BridgeEvent
import com.adriantache.antigravitywrapper.bridge.ComposerBridgeProtocol
import com.adriantache.antigravitywrapper.bridge.ComposerState
import com.adriantache.antigravitywrapper.bridge.SlashCommandOption
import com.adriantache.antigravitywrapper.bridge.SlashQueryMatch
import com.adriantache.antigravitywrapper.bridge.UsageQuotaItem
import com.adriantache.antigravitywrapper.bridge.UsageSection
import com.adriantache.antigravitywrapper.ui.components.EnterKeyAction
import com.adriantache.antigravitywrapper.ui.components.isDirectionalKeyCode
import com.adriantache.antigravitywrapper.ui.components.resolveExternalKeyboardEnterAction
import com.adriantache.antigravitywrapper.ui.components.shouldConsumeUnconsumedDirectionalKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerBridgeProtocolTest {

    @Test
    fun parseEvent_composerState_populatesAllFields() {
        val raw = """
            {
              "type": "composerState",
              "hasComposer": true,
              "conversationKey": "id:c8a360ee-ba51-4cab-9a3d-94ff9e87fd31",
              "currentModel": "Gemini 4 Neon High",
              "currentPermissions": "Turbo",
              "isGenerating": true,
              "hasVoiceButton": true,
              "hasAttach": true,
              "composerLeftFraction": 0.25,
              "composerRightFraction": 0.92
            }
        """.trimIndent()

        val event = ComposerBridgeProtocol.parseEvent(raw) as BridgeEvent.ComposerStateChanged
        assertTrue(event.state.hasComposer)
        assertEquals("id:c8a360ee-ba51-4cab-9a3d-94ff9e87fd31", event.state.conversationKey)
        assertEquals("Gemini 4 Neon High", event.state.currentModel)
        assertEquals("Turbo", event.state.currentPermissions)
        assertTrue(event.state.isGenerating)
        assertTrue(event.state.hasVoiceButton)
        assertTrue(event.state.hasAttach)
        assertEquals(0.25f, event.state.composerLeftFraction, 0.001f)
        assertEquals(0.92f, event.state.composerRightFraction, 0.001f)
    }

    @Test
    fun parseEvent_modelsList_parsesModelsAndFlags() {
        val raw = """
            {
              "type": "modelsList",
              "hasViewUsage": true,
              "models": [
                {
                  "name": "Gemini 4 Neon",
                  "effort": "High",
                  "badge": "New",
                  "fullText": "Gemini 4 Neon High New",
                  "disabled": false,
                  "isSelected": true
                },
                {
                  "name": "Gemini 4 Carbon",
                  "effort": "",
                  "badge": "Unavailable",
                  "fullText": "Gemini 4 Carbon Unavailable",
                  "disabled": true,
                  "isSelected": false
                }
              ]
            }
        """.trimIndent()

        val event = ComposerBridgeProtocol.parseEvent(raw) as BridgeEvent.ModelsLoaded
        assertTrue(event.hasViewUsage)
        assertEquals(2, event.models.size)

        val first = event.models[0]
        assertEquals("Gemini 4 Neon", first.name)
        assertEquals("High", first.effort)
        assertEquals("New", first.badge)
        assertFalse(first.isDisabled)
        assertTrue(first.isSelected)

        val second = event.models[1]
        assertEquals("Gemini 4 Carbon", second.name)
        assertEquals("Unavailable", second.badge)
        assertTrue(second.isDisabled)
        assertFalse(second.isSelected)
    }

    @Test
    fun parseEvent_modelsList_normalizesMultilineNames() {
        val raw = """
            {
              "type": "modelsList",
              "hasViewUsage": true,
              "models": [
                {
                  "name": "Gemini 4 Neon\nHigh",
                  "effort": "High\n",
                  "badge": " New ",
                  "fullText": "Gemini 4 Neon\nHigh\nNew",
                  "disabled": false,
                  "isSelected": true
                }
              ]
            }
        """.trimIndent()

        val event = ComposerBridgeProtocol.parseEvent(raw) as BridgeEvent.ModelsLoaded
        assertEquals("Gemini 4 Neon High", event.models[0].name)
        assertEquals("High", event.models[0].effort)
        assertEquals("New", event.models[0].badge)
    }

    @Test
    fun parseEvent_sendResultAndScrollStateAndNotifications() {
        val sendOk = ComposerBridgeProtocol.parseEvent("""{"type":"sendResult","ok":true,"error":""}""")
            as BridgeEvent.SendResult
        assertTrue(sendOk.ok)
        assertNull(sendOk.error)

        val sendErr = ComposerBridgeProtocol.parseEvent("""{"type":"sendResult","ok":false,"error":"Editor missing"}""")
            as BridgeEvent.SendResult
        assertFalse(sendErr.ok)
        assertEquals("Editor missing", sendErr.error)

        val scroll = ComposerBridgeProtocol.parseEvent("""{"type":"scrollState","canScrollUp":true}""")
            as BridgeEvent.ScrollStateChanged
        assertTrue(scroll.canScrollUp)

        val notif = ComposerBridgeProtocol.parseEvent(
            """{"type":"notification","title":"Done","body":"Task finished","url":"https://antigravity.google.com/r/123"}"""
        ) as BridgeEvent.WebNotification
        assertEquals("Done", notif.title)
        assertEquals("Task finished", notif.body)
        assertEquals("https://antigravity.google.com/r/123", notif.url)

        val attachOk = ComposerBridgeProtocol.parseEvent(
            """{"type":"attachResult","ok":true,"names":["photo.jpg","notes.txt"],"error":""}"""
        ) as BridgeEvent.AttachResult
        assertTrue(attachOk.ok)
        assertEquals(listOf("photo.jpg", "notes.txt"), attachOk.fileNames)
        assertNull(attachOk.error)

        val subOpts = ComposerBridgeProtocol.parseEvent(
            """
            {
              "type": "modelSubOptions",
              "parentName": "Gemini 4 Neon",
              "parentFullText": "Gemini 4 Neon High New",
              "options": [
                {"name": "High", "effort": "", "badge": "", "fullText": "High", "disabled": false, "isSelected": true},
                {"name": "Medium", "effort": "", "badge": "", "fullText": "Medium", "disabled": false, "isSelected": false}
              ]
            }
            """.trimIndent()
        ) as BridgeEvent.ModelSubOptions
        assertEquals("Gemini 4 Neon", subOpts.parentName)
        assertEquals(2, subOpts.options.size)
        assertEquals("High", subOpts.options[0].name)
        assertTrue(subOpts.options[0].isSelected)

        val selectDone = ComposerBridgeProtocol.parseEvent("""{"type":"modelSelectResult","done":true}""")
            as BridgeEvent.ModelSelectResult
        assertTrue(selectDone.done)

        assertEquals(
            BridgeEvent.RequestNativeFocus,
            ComposerBridgeProtocol.parseEvent("""{"type":"requestNativeFocus"}""")
        )

        val backHandled = ComposerBridgeProtocol.parseEvent(
            """{"type":"navigateBackResult","requestId":"back_1","handled":true,"onConversationList":false,"action":"clickedBack"}"""
        ) as BridgeEvent.BackNavigationResult
        assertEquals("back_1", backHandled.requestId)
        assertTrue(backHandled.handled)
        assertFalse(backHandled.onConversationList)
        assertEquals("clickedBack", backHandled.action)

        val backOnList = ComposerBridgeProtocol.parseEvent(
            """{"type":"navigateBackResult","requestId":"back_2","handled":false,"onConversationList":true,"action":"onList"}"""
        ) as BridgeEvent.BackNavigationResult
        assertEquals("back_2", backOnList.requestId)
        assertFalse(backOnList.handled)
        assertTrue(backOnList.onConversationList)
        assertEquals("onList", backOnList.action)

        val usage = ComposerBridgeProtocol.parseEvent(
            """
            {
              "type": "usageLoaded",
              "sections": [
                {
                  "title": "Gemini Models",
                  "items": [
                    {"label": "Weekly limit", "percentLeft": 91, "percentText": "91% left", "resetText": "Resets in 6d 21h"},
                    {"label": "5h limit", "percentLeft": 67, "percentText": "67% left", "resetText": "Resets in 2h 24m"}
                  ]
                },
                {
                  "title": "Claude and GPT models",
                  "items": [
                    {"label": "Weekly limit", "percentLeft": 100, "percentText": "100% left", "resetText": ""}
                  ]
                }
              ]
            }
            """.trimIndent()
        ) as BridgeEvent.UsageLoaded
        assertEquals(2, usage.sections.size)
        assertEquals("Gemini Models", usage.sections[0].title)
        assertEquals(91, usage.sections[0].items[0].percentLeft)
        assertEquals("Resets in 6d 21h", usage.sections[0].items[0].resetText)
    }

    @Test
    fun filterRelevantUsageSections_matchesActiveModelFamily() {
        val sections = listOf(
            UsageSection("Gemini Models", listOf(UsageQuotaItem("5h limit", 67, "67% left"))),
            UsageSection("Claude and GPT models", listOf(UsageQuotaItem("5h limit", 100, "100% left")))
        )

        val geminiOnly = ComposerBridgeProtocol.filterRelevantUsageSections(sections, "Gemini 4 Neon High")
        assertEquals(1, geminiOnly.size)
        assertEquals("Gemini Models", geminiOnly[0].title)

        val orchestratorOnly = ComposerBridgeProtocol.filterRelevantUsageSections(sections, "Orchestrator Gemini 4 Neon Extra High")
        assertEquals(1, orchestratorOnly.size)
        assertEquals("Gemini Models", orchestratorOnly[0].title)

        val claudeOnly = ComposerBridgeProtocol.filterRelevantUsageSections(sections, "Claude Sonnet 5.5 Medium")
        assertEquals(1, claudeOnly.size)
        assertEquals("Claude and GPT models", claudeOnly[0].title)

        val gptOnly = ComposerBridgeProtocol.filterRelevantUsageSections(sections, "GPT-OSS 120B (Medium)")
        assertEquals(1, gptOnly.size)
        assertEquals("Claude and GPT models", gptOnly[0].title)

        val unknownFallback = ComposerBridgeProtocol.filterRelevantUsageSections(sections, "Some Future Model")
        assertEquals(2, unknownFallback.size)
    }

    @Test
    fun parseEvent_invalidOrUnknownJson_returnsNull() {
        assertNull(ComposerBridgeProtocol.parseEvent(null))
        assertNull(ComposerBridgeProtocol.parseEvent(""))
        assertNull(ComposerBridgeProtocol.parseEvent("not json"))
        assertNull(ComposerBridgeProtocol.parseEvent("""{"type":"unknown"}"""))
    }

    @Test
    fun encodeConfigAndCommands_produceValidJson() {
        val cfgJson = JSONObject(
            ComposerBridgeProtocol.encodeConfig(
                BridgeConfig(
                    nativeComposerEnabled = true,
                    showVoiceButton = false,
                    isTablet = true,
                    isDesktopMode = true,
                    enhancedWebComposer = true,
                    composerSpacerPx = 112
                )
            )
        )
        assertEquals("config", cfgJson.getString("type"))
        assertTrue(cfgJson.getBoolean("nativeComposerEnabled"))
        assertFalse(cfgJson.getBoolean("showVoiceButton"))
        assertTrue(cfgJson.getBoolean("isTablet"))
        assertTrue(cfgJson.getBoolean("isDesktopMode"))
        assertTrue(cfgJson.getBoolean("enhancedWebComposer"))
        assertEquals(112, cfgJson.getInt("composerSpacerPx"))

        val sendJson = JSONObject(ComposerBridgeProtocol.encodeSend("Hello\nWorld"))
        assertEquals("send", sendJson.getString("type"))
        assertEquals("Hello\nWorld", sendJson.getString("text"))

        val modelJson = JSONObject(
            ComposerBridgeProtocol.encodeSelectModel(
                fullText = "Gemini 4 Neon High New",
                name = "Gemini 4 Neon",
                subFullText = "Medium",
                subName = "Medium"
            )
        )
        assertEquals("selectModel", modelJson.getString("type"))
        assertEquals("Gemini 4 Neon High New", modelJson.getString("fullText"))
        assertEquals("Gemini 4 Neon", modelJson.getString("name"))
        assertEquals("Medium", modelJson.getString("subFullText"))
        assertEquals("Medium", modelJson.getString("subName"))

        val batchStart = JSONObject(ComposerBridgeProtocol.encodeAttachBatchStart("b_1", 2))
        assertEquals("attachBatchStart", batchStart.getString("type"))
        assertEquals("b_1", batchStart.getString("batchId"))
        assertEquals(2, batchStart.getInt("fileCount"))

        val fileStart = JSONObject(ComposerBridgeProtocol.encodeAttachFileStart("b_1", 0, "img.png", "image/png"))
        assertEquals("attachFileStart", fileStart.getString("type"))
        assertEquals("img.png", fileStart.getString("name"))
        assertEquals("image/png", fileStart.getString("mimeType"))

        val fileChunk = JSONObject(ComposerBridgeProtocol.encodeAttachFileChunk("b_1", 0, "YWJj"))
        assertEquals("attachFileChunk", fileChunk.getString("type"))
        assertEquals("YWJj", fileChunk.getString("data"))

        val batchCommit = JSONObject(ComposerBridgeProtocol.encodeAttachBatchCommit("b_1"))
        assertEquals("attachBatchCommit", batchCommit.getString("type"))
        assertEquals("b_1", batchCommit.getString("batchId"))

        val navBack = JSONObject(ComposerBridgeProtocol.encodeNavigateBack("back_42"))
        assertEquals("navigateBack", navBack.getString("type"))
        assertEquals("back_42", navBack.getString("requestId"))

        val exportBlob = JSONObject(
            ComposerBridgeProtocol.encodeExportBlob(
                requestId = "exp_7",
                url = "blob:https://antigravity.static.usercontent.goog/abc",
                fileName = "plan.md",
                mimeType = "text/markdown"
            )
        )
        assertEquals("exportBlob", exportBlob.getString("type"))
        assertEquals("exp_7", exportBlob.getString("requestId"))
        assertEquals("blob:https://antigravity.static.usercontent.goog/abc", exportBlob.getString("url"))
        assertEquals("plan.md", exportBlob.getString("fileName"))
        assertEquals("text/markdown", exportBlob.getString("mimeType"))
    }

    @Test
    fun parseEvent_downloadEvents_parseAllFields() {
        val start = ComposerBridgeProtocol.parseEvent(
            """{"type":"downloadStart","downloadId":"dl_1","fileName":"plan.md","mimeType":"text/markdown","totalBytes":512,"sourceUrl":"blob:https://antigravity.static.usercontent.goog/1"}"""
        ) as BridgeEvent.DownloadStart
        assertEquals("dl_1", start.downloadId)
        assertEquals("plan.md", start.fileName)
        assertEquals("text/markdown", start.mimeType)
        assertEquals(512L, start.totalBytes)
        assertEquals("blob:https://antigravity.static.usercontent.goog/1", start.sourceUrl)

        val chunk = ComposerBridgeProtocol.parseEvent(
            """{"type":"downloadChunk","downloadId":"dl_1","data":"IyBIZWxsbw=="}"""
        ) as BridgeEvent.DownloadChunk
        assertEquals("dl_1", chunk.downloadId)
        assertEquals("IyBIZWxsbw==", chunk.data)

        val commit = ComposerBridgeProtocol.parseEvent(
            """{"type":"downloadCommit","downloadId":"dl_1"}"""
        ) as BridgeEvent.DownloadCommit
        assertEquals("dl_1", commit.downloadId)

        val err = ComposerBridgeProtocol.parseEvent(
            """{"type":"downloadError","downloadId":"dl_1","error":"Blob revoked"}"""
        ) as BridgeEvent.DownloadError
        assertEquals("dl_1", err.downloadId)
        assertEquals("Blob revoked", err.error)

        assertNull(ComposerBridgeProtocol.parseEvent("""{"type":"downloadStart","downloadId":""}"""))
        assertEquals(
            BridgeEvent.DownloadBridgeReady,
            ComposerBridgeProtocol.parseEvent("""{"type":"downloadBridgeReady"}""")
        )
    }

    @Test
    fun externalKeyboardEnter_sendsOnReturnAndNewlinesOnShiftReturn() {
        assertEquals(
            EnterKeyAction.SEND,
            resolveExternalKeyboardEnterAction(
                isEnterKey = true,
                isHardwareKeyboard = true,
                isShiftPressed = false,
                isKeyDown = true,
                repeatCount = 0,
                canSend = true
            )
        )
        assertEquals(
            EnterKeyAction.PASS_THROUGH,
            resolveExternalKeyboardEnterAction(
                isEnterKey = true,
                isHardwareKeyboard = true,
                isShiftPressed = true,
                isKeyDown = true,
                repeatCount = 0,
                canSend = true
            )
        )
        assertEquals(
            EnterKeyAction.PASS_THROUGH,
            resolveExternalKeyboardEnterAction(
                isEnterKey = true,
                isHardwareKeyboard = false,
                isShiftPressed = false,
                isKeyDown = true,
                repeatCount = 0,
                canSend = true
            )
        )
        assertEquals(
            EnterKeyAction.CONSUME_ONLY,
            resolveExternalKeyboardEnterAction(
                isEnterKey = true,
                isHardwareKeyboard = true,
                isShiftPressed = false,
                isKeyDown = true,
                repeatCount = 1,
                canSend = true
            )
        )
        assertEquals(
            EnterKeyAction.CONSUME_ONLY,
            resolveExternalKeyboardEnterAction(
                isEnterKey = true,
                isHardwareKeyboard = true,
                isShiftPressed = false,
                isKeyDown = true,
                repeatCount = 0,
                canSend = false
            )
        )
        assertEquals(
            EnterKeyAction.CONSUME_ONLY,
            resolveExternalKeyboardEnterAction(
                isEnterKey = true,
                isHardwareKeyboard = true,
                isShiftPressed = false,
                isKeyDown = false,
                repeatCount = 0,
                canSend = true
            )
        )
    }

    @Test
    fun floatingControlPill_isHiddenWhenNativeComposerIsActive() {
        assertFalse(shouldShowFloatingControlPill(showNativeComposer = true))
        assertTrue(shouldShowFloatingControlPill(showNativeComposer = false))
    }

    @Test
    fun usageFocusGuards_preventStealingFocusWhenUnfocusedAndPreserveWhenFocused() {
        assertFalse(shouldBlockWebViewFocusDuringUsage(isLoadingUsage = false, isComposerFocused = false))
        assertFalse(shouldBlockWebViewFocusDuringUsage(isLoadingUsage = false, isComposerFocused = true))
        assertFalse(shouldBlockWebViewFocusDuringUsage(isLoadingUsage = true, isComposerFocused = false))
        assertTrue(shouldBlockWebViewFocusDuringUsage(isLoadingUsage = true, isComposerFocused = true))

        assertFalse(shouldAcceptNativeFocusRequest(isLoadingUsage = true, nowMs = 2000L, suppressUntilMs = 0L))
        assertFalse(shouldAcceptNativeFocusRequest(isLoadingUsage = false, nowMs = 1500L, suppressUntilMs = 2000L))
        assertTrue(shouldAcceptNativeFocusRequest(isLoadingUsage = false, nowMs = 2000L, suppressUntilMs = 2000L))
        assertTrue(shouldAcceptNativeFocusRequest(isLoadingUsage = false, nowMs = 2500L, suppressUntilMs = 2000L))
    }

    @Test
    fun bridgeScript_usesReactImmuneCollapseAttrsAndOverlayFocusGuard() {
        val script = AntigravityBridgeScript.SCRIPT
        assertTrue(script.contains("data-agy-empty-composer-shell"))
        assertTrue(script.contains("data-agy-empty-shell-inner"))
        assertTrue(script.contains("data-agy-empty-composer-parent"))
        assertTrue(script.contains("beginOverlayScrape"))
        assertTrue(script.contains("endOverlayScrape"))
        assertTrue(script.contains("findAllComposerRoots"))

        val downloadScript = AntigravityDownloadScript.SCRIPT
        assertTrue(downloadScript.contains("wrapUrlApi"))
        assertTrue(downloadScript.contains("installDownloadInterceptor"))
        assertTrue(downloadScript.contains("exportBlob"))
        assertTrue(downloadScript.contains("blob:null/"))
    }

    @Test
    fun bridgeScript_supportsDraftSyncAndSlashCommandScraping() {
        val script = AntigravityBridgeScript.SCRIPT
        assertTrue(script.contains("readEditorText"))
        assertTrue(script.contains("setLexicalDraft"))
        assertTrue(script.contains("scrapeSlashCommands"))
        assertTrue(script.contains("webDraftChanged"))
        assertTrue(script.contains("webDraftSnapshot"))
        assertTrue(script.contains("slashCommandsList"))
        assertTrue(script.contains("agy-scraping-slash"))
    }

    @Test
    fun parseEvent_draftAndSlashCommands_parseNormalizeAndDeduplicate() {
        val changed = ComposerBridgeProtocol.parseEvent(
            """{"type":"webDraftChanged","text":"Hello world","conversationKey":"id:abc"}"""
        ) as BridgeEvent.WebDraftChanged
        assertEquals("Hello world", changed.text)
        assertEquals("id:abc", changed.conversationKey)
        assertFalse(changed.isSnapshot)

        val snapshot = ComposerBridgeProtocol.parseEvent(
            """{"type":"webDraftSnapshot","text":"Synced","conversationKey":"id:xyz","hasEditor":false}"""
        ) as BridgeEvent.WebDraftChanged
        assertEquals("Synced", snapshot.text)
        assertEquals("id:xyz", snapshot.conversationKey)
        assertTrue(snapshot.isSnapshot)
        assertFalse(snapshot.hasEditor)

        val slash = ComposerBridgeProtocol.parseEvent(
            """
            {
              "type": "slashCommandsList",
              "conversationKey": "id:abc",
              "ok": true,
              "items": [
                {"command": "plan", "label": "plan", "description": "Switch to planning mode", "category": "Commands"},
                {"command": "/plan", "label": "plan", "description": "Duplicate should be ignored", "category": "Commands"},
                {"command": "/compact", "label": "compact", "description": "Compact context", "category": "Commands"},
                {"command": "/", "label": "", "description": "Invalid slash only"}
              ]
            }
            """.trimIndent()
        ) as BridgeEvent.SlashCommandsLoaded
        assertEquals("id:abc", slash.conversationKey)
        assertTrue(slash.ok)
        assertEquals(2, slash.items.size)
        assertEquals("/plan", slash.items[0].command)
        assertEquals("plan", slash.items[0].label)
        assertEquals("Switch to planning mode", slash.items[0].description)
        assertEquals("Commands", slash.items[0].category)
        assertEquals("/compact", slash.items[1].command)
    }

    @Test
    fun encodeDraftAndSlashCommands_produceValidJson() {
        val setDraft = JSONObject(ComposerBridgeProtocol.encodeSetDraft("Draft text", focus = true))
        assertEquals("setDraft", setDraft.getString("type"))
        assertEquals("Draft text", setDraft.getString("text"))
        assertTrue(setDraft.getBoolean("focus"))

        val getDraft = JSONObject(ComposerBridgeProtocol.encodeGetDraft())
        assertEquals("getDraft", getDraft.getString("type"))

        val getSlash = JSONObject(ComposerBridgeProtocol.encodeGetSlashCommands("pl"))
        assertEquals("getSlashCommands", getSlash.getString("type"))
        assertEquals("pl", getSlash.getString("query"))
    }

    @Test
    fun findActiveSlashQuery_matchesValidTokensAndIgnoresUrlsOrPaths() {
        assertEquals(
            SlashQueryMatch(0, 1, ""),
            ComposerBridgeProtocol.findActiveSlashQuery("/", 1)
        )
        assertEquals(
            SlashQueryMatch(0, 5, "plan"),
            ComposerBridgeProtocol.findActiveSlashQuery("/plan", 5)
        )
        assertEquals(
            SlashQueryMatch(6, 9, "sk"),
            ComposerBridgeProtocol.findActiveSlashQuery("hello /sk world", 9)
        )
        assertEquals(
            SlashQueryMatch(4, 9, "test"),
            ComposerBridgeProtocol.findActiveSlashQuery("foo\n/test", 9)
        )

        assertNull(ComposerBridgeProtocol.findActiveSlashQuery("https://example.com", 19))
        assertNull(ComposerBridgeProtocol.findActiveSlashQuery("app/src/main", 12))
        assertNull(ComposerBridgeProtocol.findActiveSlashQuery("/usr/bin", 8))
        assertNull(ComposerBridgeProtocol.findActiveSlashQuery("/plan ", 6))
        assertNull(ComposerBridgeProtocol.findActiveSlashQuery("/plan", 5, hasSelection = true))
    }

    @Test
    fun filterSlashCommands_ranksExactThenPrefixThenSubstringThenDescription() {
        val items = listOf(
            SlashCommandOption("/explain", "explain", "Explain code"),
            SlashCommandOption("/my-plan", "my-plan", "Custom workflow"),
            SlashCommandOption("/plan", "plan", "Enter plan mode"),
            SlashCommandOption("/planning", "planning", "Detailed planning"),
            SlashCommandOption("/review", "review", "Create a plan review")
        )

        assertEquals(items, ComposerBridgeProtocol.filterSlashCommands(items, ""))

        val filtered = ComposerBridgeProtocol.filterSlashCommands(items, "plan")
        assertEquals(
            listOf("/plan", "/planning", "/my-plan", "/review"),
            filtered.map { it.command }
        )
    }

    @Test
    fun applySlashCommandSelection_insertsCommandAndUpdatesCursorCleanly() {
        val (text1, cursor1) = ComposerBridgeProtocol.applySlashCommandSelection(
            text = "/pl",
            match = SlashQueryMatch(0, 3, "pl"),
            command = "/plan"
        )
        assertEquals("/plan ", text1)
        assertEquals(6, cursor1)

        val (text2, cursor2) = ComposerBridgeProtocol.applySlashCommandSelection(
            text = "please /sk now",
            match = SlashQueryMatch(7, 10, "sk"),
            command = "skill-one"
        )
        assertEquals("please /skill-one now", text2)
        assertEquals(18, cursor2)
    }

    @Test
    fun shouldConsumeUnconsumedDirectionalKey_consumesArrowsOnly() {
        assertTrue(shouldConsumeUnconsumedDirectionalKey(Key.DirectionUp))
        assertTrue(shouldConsumeUnconsumedDirectionalKey(Key.DirectionDown))
        assertTrue(shouldConsumeUnconsumedDirectionalKey(Key.DirectionLeft))
        assertTrue(shouldConsumeUnconsumedDirectionalKey(Key.DirectionRight))

        assertFalse(shouldConsumeUnconsumedDirectionalKey(Key.Enter))
        assertFalse(shouldConsumeUnconsumedDirectionalKey(Key.Escape))
        assertFalse(shouldConsumeUnconsumedDirectionalKey(Key.Tab))
        assertFalse(shouldConsumeUnconsumedDirectionalKey(Key.A))

        assertTrue(isDirectionalKeyCode(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(isDirectionalKeyCode(android.view.KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(isDirectionalKeyCode(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(isDirectionalKeyCode(android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse(isDirectionalKeyCode(android.view.KeyEvent.KEYCODE_ENTER))
        assertFalse(isDirectionalKeyCode(android.view.KeyEvent.KEYCODE_TAB))
    }

    @Test
    fun resolveConversationDraftTransition_preservesDraftAcrossTransientReloadAndLayoutShifts() {
        // 1. Transient boot/reload key ("url:/remote") never swallows active draft
        val transientReload = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "id:conv-1",
            currentDraftText = "Important unsent message",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "url:/remote",
                isUserNavigation = false
            ),
            pendingReloadReset = true,
            existingDrafts = mapOf("id:conv-1" to "Important unsent message")
        )
        assertEquals("id:conv-1", transientReload.nextActiveKey)
        assertEquals("Important unsent message", transientReload.nextDraftText)
        assertTrue(transientReload.preserveSelection)
        assertFalse(transientReload.didSwitchConversation)
        assertFalse(transientReload.clearPendingReloadReset)

        // 2. Involuntary key promotion ("new:Project" -> "id:conv-1") keeps text on screen & moves draft cleanly
        val newToId = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "new:AntigravityWrapper",
            currentDraftText = "Follow-up while session initializes",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "id:conv-1",
                fallbackConversationKey = "conv:fix input bug",
                isUserNavigation = false
            ),
            pendingReloadReset = false,
            existingDrafts = mapOf("new:AntigravityWrapper" to "Follow-up while session initializes")
        )
        assertEquals("id:conv-1", newToId.nextActiveKey)
        assertEquals("Follow-up while session initializes", newToId.nextDraftText)
        assertTrue(newToId.preserveSelection)
        assertFalse(newToId.didSwitchConversation)
        assertEquals("Follow-up while session initializes", newToId.updatedDrafts["id:conv-1"])
        assertNull(newToId.updatedDrafts["new:AntigravityWrapper"])

        // 3. Involuntary title update ("conv:old" -> "conv:new") without user navigation keeps text intact
        val titleRename = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "conv:initial title",
            currentDraftText = "Still typing here",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "conv:auto generated title",
                isUserNavigation = false
            ),
            pendingReloadReset = false,
            existingDrafts = mapOf("conv:initial title" to "Still typing here")
        )
        assertEquals("conv:auto generated title", titleRename.nextActiveKey)
        assertEquals("Still typing here", titleRename.nextDraftText)
        assertTrue(titleRename.preserveSelection)
        assertFalse(titleRename.didSwitchConversation)
        assertEquals("Still typing here", titleRename.updatedDrafts["conv:auto generated title"])
    }

    @Test
    fun resolveConversationDraftTransition_savesAndRestoresAcrossSwitchesReloadsAndLegacyKeys() {
        var drafts = mapOf<String, String>()

        // User is in Conversation A ("id:conv-a") with a written draft, then taps Conversation B ("id:conv-b")
        val switchToB = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "id:conv-a",
            currentDraftText = "My detailed bug report",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "id:conv-b",
                isUserNavigation = true
            ),
            pendingReloadReset = false,
            existingDrafts = drafts
        )
        drafts = switchToB.updatedDrafts
        assertEquals("id:conv-b", switchToB.nextActiveKey)
        assertEquals("", switchToB.nextDraftText)
        assertTrue(switchToB.didSwitchConversation)
        assertEquals("My detailed bug report", drafts["id:conv-a"])

        // User taps back to Conversation A -> draft is restored
        val backToA = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "id:conv-b",
            currentDraftText = "",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "id:conv-a",
                isUserNavigation = true
            ),
            pendingReloadReset = false,
            existingDrafts = drafts
        )
        assertEquals("id:conv-a", backToA.nextActiveKey)
        assertEquals("My detailed bug report", backToA.nextDraftText)
        assertTrue(backToA.didSwitchConversation)

        // Page reload resets to "projects_list" while typing -> saves under "id:conv-a" and restores on return
        val reloadToList = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "id:conv-a",
            currentDraftText = "My detailed bug report v2",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "projects_list",
                isUserNavigation = false
            ),
            pendingReloadReset = true,
            existingDrafts = drafts
        )
        drafts = reloadToList.updatedDrafts
        assertEquals("projects_list", reloadToList.nextActiveKey)
        assertEquals("", reloadToList.nextDraftText)
        assertTrue(reloadToList.clearPendingReloadReset)
        assertEquals("My detailed bug report v2", drafts["id:conv-a"])

        // Legacy v1.2.3-v1.2.13 stranded draft ("sidebar:Fix Native Input 2m ago") rescues & promotes to "id:..."
        val legacyRescue = ComposerBridgeProtocol.resolveConversationDraftTransition(
            activeKey = "projects_list",
            currentDraftText = "",
            incomingState = ComposerState(
                hasComposer = true,
                conversationKey = "id:377d4fca-7046-42a8-9c89-7e2022900a21",
                fallbackConversationKey = "conv:fix native input",
                isUserNavigation = true
            ),
            pendingReloadReset = false,
            existingDrafts = mapOf("sidebar:Fix Native Input 2m ago" to "Rescued legacy draft")
        )
        assertEquals("Rescued legacy draft", legacyRescue.nextDraftText)
        assertEquals(
            "Rescued legacy draft",
            legacyRescue.updatedDrafts["id:377d4fca-7046-42a8-9c89-7e2022900a21"]
        )
        assertNull(legacyRescue.updatedDrafts["sidebar:Fix Native Input 2m ago"])
    }

    @Test
    fun computeRemainingDraftAfterSend_clearsSentPrefixWithoutSwallowingNewTyping() {
        assertEquals("", ComposerBridgeProtocol.computeRemainingDraftAfterSend("Hello", "Hello"))
        assertEquals("", ComposerBridgeProtocol.computeRemainingDraftAfterSend("Hello", null))
        assertEquals(
            "extra words",
            ComposerBridgeProtocol.computeRemainingDraftAfterSend("Hello\nextra words", "Hello")
        )
        assertEquals(
            "Completely new draft",
            ComposerBridgeProtocol.computeRemainingDraftAfterSend("Completely new draft", "Old sent")
        )
    }

    @Test
    fun bridgeScript_usesStableConversationIdentityAndNeverQueriesGlobalMarkdownHeadings() {
        val script = AntigravityBridgeScript.SCRIPT
        assertTrue(script.contains("computeConversationIdentity"))
        assertTrue(script.contains("extractConversationIdFromFiber"))
        assertTrue(script.contains("isRootObscuredByAnotherRootPane"))
        assertTrue(script.contains("markUserNavigation"))
        assertTrue(script.contains("fallbackConversationKey"))
        assertFalse(script.contains("document.querySelector('h1, h2')"))
    }

    @Test
    fun bridgeScript_closesOpenSidebarOnBackAndPreventsToggleLoop() {
        val script = AntigravityBridgeScript.SCRIPT
        assertTrue(script.contains("findOpenLeftSidebarInfo"))
        assertTrue(script.contains("findLeftSidebarCloseAction"))
        assertTrue(script.contains("findSidebarBackdrop"))
        assertTrue(script.contains("findOpenRightSidebarCloseButton"))
        assertTrue(script.contains("dismissOpenSidebar"))
        assertTrue(script.contains("suppressSidebarToggleOpen"))

        val navBackStart = script.indexOf("function handleNavigateBack(")
        assertTrue(navBackStart >= 0)
        val navBackBody = script.substring(navBackStart, (navBackStart + 1600).coerceAtMost(script.length))
        val overlayIdx = navBackBody.indexOf("dismissOpenWebOverlay()")
        val sidebarIdx = navBackBody.indexOf("dismissOpenSidebar()")
        val convListIdx = navBackBody.indexOf("isConversationListVisible()")
        val backBtnIdx = navBackBody.indexOf("findConversationBackButton(suppressSidebarToggleOpen)")

        assertTrue(overlayIdx in 0 until sidebarIdx)
        assertTrue(sidebarIdx in 0 until convListIdx)
        assertTrue(convListIdx in 0 until backBtnIdx)

        val closeSidebarEvent = ComposerBridgeProtocol.parseEvent(
            """{"type":"navigateBackResult","requestId":"back_3","handled":true,"onConversationList":false,"action":"closeSidebar"}"""
        ) as BridgeEvent.BackNavigationResult
        assertEquals("back_3", closeSidebarEvent.requestId)
        assertTrue(closeSidebarEvent.handled)
        assertFalse(closeSidebarEvent.onConversationList)
        assertEquals("closeSidebar", closeSidebarEvent.action)

        val closeRightSidebarEvent = ComposerBridgeProtocol.parseEvent(
            """{"type":"navigateBackResult","requestId":"back_4","handled":true,"onConversationList":false,"action":"closeRightSidebar"}"""
        ) as BridgeEvent.BackNavigationResult
        assertTrue(closeRightSidebarEvent.handled)
        assertEquals("closeRightSidebar", closeRightSidebarEvent.action)
    }
}
