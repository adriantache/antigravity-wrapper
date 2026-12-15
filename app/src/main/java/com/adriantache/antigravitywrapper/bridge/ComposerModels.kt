package com.adriantache.antigravitywrapper.bridge

import org.json.JSONArray
import org.json.JSONObject

data class ComposerState(
    val hasComposer: Boolean = false,
    val conversationKey: String = "",
    val fallbackConversationKey: String = "",
    val isUserNavigation: Boolean = false,
    val currentModel: String = "",
    val currentPermissions: String = "",
    val isGenerating: Boolean = false,
    val hasVoiceButton: Boolean = false,
    val hasAttach: Boolean = false,
    val composerLeftFraction: Float = 0f,
    val composerRightFraction: Float = 1f
)

data class DraftTransitionResult(
    val nextActiveKey: String,
    val nextDraftText: String,
    val preserveSelection: Boolean,
    val updatedDrafts: Map<String, String>,
    val keysToPersist: Map<String, String>,
    val didSwitchConversation: Boolean,
    val clearPendingReloadReset: Boolean
)

data class ModelOption(
    val name: String,
    val effort: String = "",
    val badge: String = "",
    val fullText: String,
    val isDisabled: Boolean = false,
    val isSelected: Boolean = false
)

data class PermissionOption(
    val label: String,
    val description: String = "",
    val isSelected: Boolean = false
)

data class UsageQuotaItem(
    val label: String,
    val percentLeft: Int = -1,
    val percentText: String = "",
    val resetText: String = ""
)

data class UsageSection(
    val title: String,
    val items: List<UsageQuotaItem>
)

data class SlashCommandOption(
    val command: String,
    val label: String,
    val description: String = "",
    val category: String = ""
)

data class SlashQueryMatch(
    val startIndex: Int,
    val endIndex: Int,
    val query: String
)

data class BridgeConfig(
    val nativeComposerEnabled: Boolean,
    val showVoiceButton: Boolean,
    val isTablet: Boolean,
    val isDesktopMode: Boolean = false,
    val enhancedWebComposer: Boolean = true,
    val composerSpacerPx: Int = 0
)

data class AttachedFilePayload(
    val name: String,
    val mimeType: String,
    val base64Data: String
)

sealed class BridgeEvent {
    data object Ready : BridgeEvent()
    data class ComposerStateChanged(val state: ComposerState) : BridgeEvent()
    data class ModelsLoaded(
        val models: List<ModelOption>,
        val hasViewUsage: Boolean = false
    ) : BridgeEvent()
    data class ModelSubOptions(
        val parentName: String,
        val parentFullText: String,
        val options: List<ModelOption>
    ) : BridgeEvent()
    data class ModelSelectResult(val done: Boolean) : BridgeEvent()
    data class PermissionsLoaded(val options: List<PermissionOption>) : BridgeEvent()
    data class UsageLoaded(val sections: List<UsageSection>) : BridgeEvent()
    data class ScrollStateChanged(val canScrollUp: Boolean) : BridgeEvent()
    data class SendResult(val ok: Boolean, val error: String? = null) : BridgeEvent()
    data class AttachResult(
        val ok: Boolean,
        val fileNames: List<String> = emptyList(),
        val error: String? = null
    ) : BridgeEvent()
    data object RequestNativeFocus : BridgeEvent()
    data class BackNavigationResult(
        val requestId: String,
        val handled: Boolean,
        val onConversationList: Boolean = false,
        val action: String = ""
    ) : BridgeEvent()
    data class WebNotification(val title: String, val body: String, val url: String) : BridgeEvent()
    data object DownloadBridgeReady : BridgeEvent()
    data class DownloadStart(
        val downloadId: String,
        val fileName: String,
        val mimeType: String,
        val totalBytes: Long,
        val sourceUrl: String = ""
    ) : BridgeEvent()
    data class DownloadChunk(val downloadId: String, val data: String) : BridgeEvent()
    data class DownloadCommit(val downloadId: String) : BridgeEvent()
    data class DownloadError(val downloadId: String, val error: String) : BridgeEvent()
    data class WebDraftChanged(
        val text: String,
        val conversationKey: String = "",
        val isSnapshot: Boolean = false,
        val hasEditor: Boolean = true
    ) : BridgeEvent()
    data class SlashCommandsLoaded(
        val conversationKey: String = "",
        val items: List<SlashCommandOption>,
        val ok: Boolean = true
    ) : BridgeEvent()
}

object ComposerBridgeProtocol {

    fun parseEvent(rawJson: String?): BridgeEvent? {
        if (rawJson.isNullOrBlank()) return null
        return try {
            val json = JSONObject(rawJson)
            when (json.optString("type")) {
                "ready" -> BridgeEvent.Ready

                "composerState" -> {
                    val leftFrac = json.optDouble("composerLeftFraction", 0.0).toFloat().coerceIn(0f, 0.9f)
                    val rightFrac = json.optDouble("composerRightFraction", 1.0).toFloat().coerceIn(leftFrac + 0.1f, 1f)
                    BridgeEvent.ComposerStateChanged(
                        ComposerState(
                            hasComposer = json.optBoolean("hasComposer", false),
                            conversationKey = normalizeSingleLine(json.optString("conversationKey", "")),
                            fallbackConversationKey = normalizeSingleLine(json.optString("fallbackConversationKey", "")),
                            isUserNavigation = json.optBoolean("isUserNavigation", false),
                            currentModel = json.optString("currentModel", ""),
                            currentPermissions = json.optString("currentPermissions", ""),
                            isGenerating = json.optBoolean("isGenerating", false),
                            hasVoiceButton = json.optBoolean("hasVoiceButton", false),
                            hasAttach = json.optBoolean("hasAttach", false),
                            composerLeftFraction = leftFrac,
                            composerRightFraction = rightFrac
                        )
                    )
                }

                "modelsList" -> BridgeEvent.ModelsLoaded(
                    models = parseModelArray(json.optJSONArray("models")),
                    hasViewUsage = json.optBoolean("hasViewUsage", false)
                )

                "modelSubOptions" -> BridgeEvent.ModelSubOptions(
                    parentName = json.optString("parentName", "").trim(),
                    parentFullText = json.optString("parentFullText", "").trim(),
                    options = parseModelArray(json.optJSONArray("options"))
                )

                "modelSelectResult" -> BridgeEvent.ModelSelectResult(
                    done = json.optBoolean("done", true)
                )

                "permissionsList" -> {
                    val arr = json.optJSONArray("items") ?: JSONArray()
                    val options = buildList {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val label = item.optString("label", "").trim()
                            if (label.isNotEmpty()) {
                                add(
                                    PermissionOption(
                                        label = label,
                                        description = item.optString("description", "").trim(),
                                        isSelected = item.optBoolean("isSelected", false)
                                    )
                                )
                            }
                        }
                    }
                    BridgeEvent.PermissionsLoaded(options)
                }

                "usageLoaded" -> {
                    val secArr = json.optJSONArray("sections") ?: JSONArray()
                    val sections = buildList {
                        for (i in 0 until secArr.length()) {
                            val sec = secArr.optJSONObject(i) ?: continue
                            val title = normalizeSingleLine(sec.optString("title", ""))
                            val itemsArr = sec.optJSONArray("items") ?: JSONArray()
                            val items = buildList {
                                for (j in 0 until itemsArr.length()) {
                                    val it = itemsArr.optJSONObject(j) ?: continue
                                    val label = normalizeSingleLine(it.optString("label", ""))
                                    if (label.isNotEmpty()) {
                                        add(
                                            UsageQuotaItem(
                                                label = label,
                                                percentLeft = it.optInt("percentLeft", -1),
                                                percentText = normalizeSingleLine(it.optString("percentText", "")),
                                                resetText = normalizeSingleLine(it.optString("resetText", ""))
                                            )
                                        )
                                    }
                                }
                            }
                            if (title.isNotEmpty() || items.isNotEmpty()) {
                                add(UsageSection(title = title.ifEmpty { "Usage" }, items = items))
                            }
                        }
                    }
                    BridgeEvent.UsageLoaded(sections)
                }

                "scrollState" -> BridgeEvent.ScrollStateChanged(
                    canScrollUp = json.optBoolean("canScrollUp", false)
                )

                "sendResult" -> BridgeEvent.SendResult(
                    ok = json.optBoolean("ok", false),
                    error = json.optString("error", "").ifBlank { null }
                )

                "attachResult" -> {
                    val arr = json.optJSONArray("names") ?: JSONArray()
                    val names = buildList {
                        for (i in 0 until arr.length()) {
                            val name = arr.optString(i, "").trim()
                            if (name.isNotEmpty()) add(name)
                        }
                    }
                    BridgeEvent.AttachResult(
                        ok = json.optBoolean("ok", false),
                        fileNames = names,
                        error = json.optString("error", "").ifBlank { null }
                    )
                }

                "requestNativeFocus" -> BridgeEvent.RequestNativeFocus

                "navigateBackResult" -> BridgeEvent.BackNavigationResult(
                    requestId = json.optString("requestId", ""),
                    handled = json.optBoolean("handled", false),
                    onConversationList = json.optBoolean("onConversationList", false),
                    action = json.optString("action", "")
                )

                "notification" -> BridgeEvent.WebNotification(
                    title = json.optString("title", "Antigravity"),
                    body = json.optString("body", ""),
                    url = json.optString("url", "")
                )

                "downloadBridgeReady" -> BridgeEvent.DownloadBridgeReady

                "downloadStart" -> {
                    val downloadId = json.optString("downloadId", "").trim()
                    if (downloadId.isEmpty()) null
                    else BridgeEvent.DownloadStart(
                        downloadId = downloadId,
                        fileName = json.optString("fileName", "").trim(),
                        mimeType = json.optString("mimeType", "").trim(),
                        totalBytes = json.optLong("totalBytes", 0L),
                        sourceUrl = json.optString("sourceUrl", "").trim()
                    )
                }

                "downloadChunk" -> {
                    val downloadId = json.optString("downloadId", "").trim()
                    if (downloadId.isEmpty()) null
                    else BridgeEvent.DownloadChunk(
                        downloadId = downloadId,
                        data = json.optString("data", "")
                    )
                }

                "downloadCommit" -> {
                    val downloadId = json.optString("downloadId", "").trim()
                    if (downloadId.isEmpty()) null
                    else BridgeEvent.DownloadCommit(downloadId = downloadId)
                }

                "downloadError" -> {
                    val downloadId = json.optString("downloadId", "").trim()
                    if (downloadId.isEmpty()) null
                    else BridgeEvent.DownloadError(
                        downloadId = downloadId,
                        error = json.optString("error", "Export failed").trim()
                    )
                }

                "webDraftChanged" -> BridgeEvent.WebDraftChanged(
                    text = json.optString("text", ""),
                    conversationKey = normalizeSingleLine(json.optString("conversationKey", "")),
                    isSnapshot = false,
                    hasEditor = json.optBoolean("hasEditor", true)
                )

                "webDraftSnapshot" -> BridgeEvent.WebDraftChanged(
                    text = json.optString("text", ""),
                    conversationKey = normalizeSingleLine(json.optString("conversationKey", "")),
                    isSnapshot = true,
                    hasEditor = json.optBoolean("hasEditor", true)
                )

                "slashCommandsList" -> {
                    val arr = json.optJSONArray("items") ?: JSONArray()
                    val seen = HashSet<String>()
                    val parsed = buildList {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val rawCmd = normalizeSingleLine(item.optString("command", ""))
                            val rawLabel = normalizeSingleLine(item.optString("label", ""))
                            val combined = rawCmd.ifEmpty { rawLabel }.trim()
                            if (combined.isEmpty()) continue
                            val normalizedCmd = if (combined.startsWith("/")) {
                                "/" + combined.drop(1).trimStart()
                            } else {
                                "/$combined"
                            }
                            if (normalizedCmd.length <= 1) continue
                            val dedupeKey = normalizedCmd.lowercase()
                            if (!seen.add(dedupeKey)) continue
                            val label = rawLabel.ifEmpty { normalizedCmd.removePrefix("/") }
                            add(
                                SlashCommandOption(
                                    command = normalizedCmd,
                                    label = label,
                                    description = normalizeSingleLine(item.optString("description", "")),
                                    category = normalizeSingleLine(item.optString("category", ""))
                                )
                            )
                        }
                    }
                    BridgeEvent.SlashCommandsLoaded(
                        conversationKey = normalizeSingleLine(json.optString("conversationKey", "")),
                        items = parsed,
                        ok = json.optBoolean("ok", true)
                    )
                }

                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeSingleLine(value: String): String =
        value.replace(Regex("\\s+"), " ").trim()

    private fun parseModelArray(arr: JSONArray?): List<ModelOption> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = normalizeSingleLine(item.optString("name", ""))
                val fullText = normalizeSingleLine(item.optString("fullText", name))
                if (name.isNotEmpty() || fullText.isNotEmpty()) {
                    add(
                        ModelOption(
                            name = name.ifEmpty { fullText },
                            effort = normalizeSingleLine(item.optString("effort", "")),
                            badge = normalizeSingleLine(item.optString("badge", "")),
                            fullText = fullText.ifEmpty { name },
                            isDisabled = item.optBoolean("disabled", false),
                            isSelected = item.optBoolean("isSelected", false)
                        )
                    )
                }
            }
        }
    }

    fun encodeConfig(config: BridgeConfig): String = JSONObject().apply {
        put("type", "config")
        put("nativeComposerEnabled", config.nativeComposerEnabled)
        put("showVoiceButton", config.showVoiceButton)
        put("isTablet", config.isTablet)
        put("isDesktopMode", config.isDesktopMode)
        put("enhancedWebComposer", config.enhancedWebComposer)
        put("composerSpacerPx", config.composerSpacerPx)
    }.toString()

    fun encodeSend(text: String): String = JSONObject().apply {
        put("type", "send")
        put("text", text)
    }.toString()

    fun encodeSelectModel(
        fullText: String,
        name: String,
        subFullText: String? = null,
        subName: String? = null
    ): String = JSONObject().apply {
        put("type", "selectModel")
        put("fullText", fullText)
        put("name", name)
        if (!subFullText.isNullOrBlank()) put("subFullText", subFullText)
        if (!subName.isNullOrBlank()) put("subName", subName)
    }.toString()

    fun encodeSelectPermission(label: String): String = JSONObject().apply {
        put("type", "selectPermission")
        put("label", label)
    }.toString()

    fun encodeSimpleCommand(type: String): String = JSONObject().apply {
        put("type", type)
    }.toString()

    fun encodeNavigateBack(requestId: String): String = JSONObject().apply {
        put("type", "navigateBack")
        put("requestId", requestId)
    }.toString()

    fun encodeAttachBatchStart(batchId: String, fileCount: Int): String = JSONObject().apply {
        put("type", "attachBatchStart")
        put("batchId", batchId)
        put("fileCount", fileCount)
    }.toString()

    fun encodeAttachFileStart(
        batchId: String,
        index: Int,
        name: String,
        mimeType: String
    ): String = JSONObject().apply {
        put("type", "attachFileStart")
        put("batchId", batchId)
        put("index", index)
        put("name", name)
        put("mimeType", mimeType)
    }.toString()

    fun encodeAttachFileChunk(
        batchId: String,
        index: Int,
        data: String
    ): String = JSONObject().apply {
        put("type", "attachFileChunk")
        put("batchId", batchId)
        put("index", index)
        put("data", data)
    }.toString()

    fun encodeAttachBatchCommit(batchId: String): String = JSONObject().apply {
        put("type", "attachBatchCommit")
        put("batchId", batchId)
    }.toString()

    fun encodeExportBlob(
        requestId: String,
        url: String,
        fileName: String = "",
        mimeType: String = ""
    ): String = JSONObject().apply {
        put("type", "exportBlob")
        put("requestId", requestId)
        put("url", url)
        put("fileName", fileName)
        put("mimeType", mimeType)
    }.toString()

    fun encodeSetDraft(text: String, focus: Boolean = false): String = JSONObject().apply {
        put("type", "setDraft")
        put("text", text)
        put("focus", focus)
    }.toString()

    fun encodeGetDraft(): String = JSONObject().apply {
        put("type", "getDraft")
    }.toString()

    fun encodeGetSlashCommands(query: String = ""): String = JSONObject().apply {
        put("type", "getSlashCommands")
        put("query", query)
    }.toString()

    fun findActiveSlashQuery(
        text: String,
        cursorIndex: Int,
        hasSelection: Boolean = false
    ): SlashQueryMatch? {
        if (hasSelection || cursorIndex <= 0 || cursorIndex > text.length) return null
        var i = cursorIndex
        while (i > 0 && !text[i - 1].isWhitespace()) {
            i--
        }
        val tokenStart = i
        if (tokenStart >= cursorIndex || text[tokenStart] != '/') return null
        if (tokenStart > 0 && !text[tokenStart - 1].isWhitespace()) return null
        val query = text.substring(tokenStart + 1, cursorIndex)
        if (query.contains('/')) return null
        return SlashQueryMatch(
            startIndex = tokenStart,
            endIndex = cursorIndex,
            query = query
        )
    }

    fun filterSlashCommands(
        commands: List<SlashCommandOption>,
        query: String
    ): List<SlashCommandOption> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return commands
        val slashQ = "/$q"
        return commands
            .filter { item ->
                item.command.lowercase().contains(q) ||
                    item.label.lowercase().contains(q) ||
                    item.description.lowercase().contains(q) ||
                    item.category.lowercase().contains(q)
            }
            .sortedBy { item ->
                val labelLower = item.label.lowercase()
                val cmdLower = item.command.lowercase()
                when {
                    labelLower == q || cmdLower == slashQ -> 0
                    labelLower.startsWith(q) || cmdLower.startsWith(slashQ) -> 1
                    labelLower.contains(q) || cmdLower.contains(q) -> 2
                    else -> 3
                }
            }
    }

    fun applySlashCommandSelection(
        text: String,
        match: SlashQueryMatch,
        command: String
    ): Pair<String, Int> {
        val trimmed = command.trim()
        val cmd = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        val before = text.substring(0, match.startIndex)
        val after = text.substring(match.endIndex)
        return if (after.startsWith(" ")) {
            val updated = before + cmd + after
            val newCursor = before.length + cmd.length + 1
            updated to newCursor
        } else {
            val inserted = "$cmd "
            val updated = before + inserted + after
            val newCursor = before.length + inserted.length
            updated to newCursor
        }
    }

    /**
     * Filters usage sections down to the quota group relevant to the currently selected model
     * (e.g. "Gemini Models" vs "Claude and GPT models"). Falls back to all sections if no
     * specific match is found.
     */
    fun filterRelevantUsageSections(
        sections: List<UsageSection>,
        currentModel: String
    ): List<UsageSection> {
        if (sections.size <= 1 || currentModel.isBlank()) return sections
        val modelLower = currentModel.lowercase()

        val isClaudeOrGpt = listOf("claude", "opus", "sonnet", "haiku", "gpt", "openai")
            .any { modelLower.contains(it) }
        val isGemini = listOf("gemini", "orchestrator", "neon", "argon", "hydrogen", "carbon", "flash")
            .any { modelLower.contains(it) }

        val matched = when {
            isClaudeOrGpt -> sections.filter { sec ->
                val t = sec.title.lowercase()
                t.contains("claude") || t.contains("gpt") || t.contains("openai")
            }
            isGemini -> sections.filter { sec ->
                sec.title.lowercase().contains("gemini")
            }
            else -> {
                val tokens = modelLower.split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 3 && it != "model" && it != "models" }
                sections.filter { sec ->
                    val t = sec.title.lowercase()
                    tokens.any { t.contains(it) }
                }
            }
        }

        return matched.ifEmpty { sections }
    }

    fun isTransientConversationKey(key: String): Boolean =
        key.isBlank() || key.startsWith("url:")

    fun findSavedDraftForConversation(
        primaryKey: String,
        fallbackKey: String,
        drafts: Map<String, String>
    ): Pair<String, String?> {
        if (primaryKey.isNotBlank()) {
            val direct = drafts[primaryKey]
            if (!direct.isNullOrEmpty()) return direct to null
        }
        if (fallbackKey.isNotBlank() && fallbackKey != primaryKey) {
            val fallback = drafts[fallbackKey]
            if (!fallback.isNullOrEmpty()) return fallback to fallbackKey
        }

        val cleanTitle = when {
            primaryKey.startsWith("conv:", ignoreCase = true) ->
                primaryKey.substring(5).trim().lowercase()
            fallbackKey.startsWith("conv:", ignoreCase = true) ->
                fallbackKey.substring(5).trim().lowercase()
            else -> ""
        }
        if (cleanTitle.length >= 3) {
            for ((k, v) in drafts) {
                if (v.isEmpty() || k == primaryKey) continue
                if (k.startsWith("conv:", ignoreCase = true) &&
                    k.substring(5).trim().lowercase() == cleanTitle
                ) {
                    return v to k
                }
                if (k.startsWith("sidebar:") || k.startsWith("header:") || k.startsWith("bar:")) {
                    val rest = k.substringAfter(':').trim().lowercase()
                    if (rest == cleanTitle ||
                        rest.startsWith("$cleanTitle ") ||
                        rest.startsWith("$cleanTitle·") ||
                        rest.startsWith("$cleanTitle•") ||
                        rest.startsWith("$cleanTitle|")
                    ) {
                        return v to k
                    }
                }
            }
        }
        return "" to null
    }

    fun resolveConversationDraftTransition(
        activeKey: String,
        currentDraftText: String,
        incomingState: ComposerState,
        pendingReloadReset: Boolean,
        existingDrafts: Map<String, String>
    ): DraftTransitionResult {
        val newKey = incomingState.conversationKey
        val fallbackKey = incomingState.fallbackConversationKey
        if (!incomingState.hasComposer || newKey.isBlank()) {
            return DraftTransitionResult(
                nextActiveKey = activeKey,
                nextDraftText = currentDraftText,
                preserveSelection = true,
                updatedDrafts = existingDrafts,
                keysToPersist = emptyMap(),
                didSwitchConversation = false,
                clearPendingReloadReset = false
            )
        }

        val drafts = LinkedHashMap(existingDrafts)
        val persist = LinkedHashMap<String, String>()

        fun putDraft(key: String, text: String) {
            if (key.isBlank()) return
            if (text.isNotEmpty()) {
                drafts[key] = text
            } else {
                drafts.remove(key)
            }
            persist[key] = text
        }

        // 0. Same active conversation key
        if (newKey == activeKey) {
            if (currentDraftText.isEmpty() && drafts[newKey].isNullOrEmpty() && fallbackKey.isNotBlank()) {
                val (rescued, migratedFrom) = findSavedDraftForConversation(newKey, fallbackKey, drafts)
                if (rescued.isNotEmpty()) {
                    putDraft(newKey, rescued)
                    if (migratedFrom != null && migratedFrom != newKey) {
                        putDraft(migratedFrom, "")
                    }
                    return DraftTransitionResult(
                        nextActiveKey = newKey,
                        nextDraftText = rescued,
                        preserveSelection = false,
                        updatedDrafts = drafts,
                        keysToPersist = persist,
                        didSwitchConversation = false,
                        clearPendingReloadReset = !isTransientConversationKey(newKey)
                    )
                }
            }
            return DraftTransitionResult(
                nextActiveKey = activeKey,
                nextDraftText = currentDraftText,
                preserveSelection = true,
                updatedDrafts = drafts,
                keysToPersist = persist,
                didSwitchConversation = false,
                clearPendingReloadReset = !isTransientConversationKey(newKey)
            )
        }

        // 1. Ignore transient boot/shell fallback keys ("url:...") when we already have a real key
        if (isTransientConversationKey(newKey) && !isTransientConversationKey(activeKey)) {
            if (currentDraftText.isNotEmpty()) {
                putDraft(activeKey, currentDraftText)
            }
            return DraftTransitionResult(
                nextActiveKey = activeKey,
                nextDraftText = currentDraftText,
                preserveSelection = true,
                updatedDrafts = drafts,
                keysToPersist = persist,
                didSwitchConversation = false,
                clearPendingReloadReset = false
            )
        }

        // 2. Initial bind from blank or transient key -> real key
        if (isTransientConversationKey(activeKey)) {
            if (currentDraftText.isNotEmpty()) {
                if (activeKey.isNotBlank()) {
                    putDraft(activeKey, "")
                }
                putDraft(newKey, currentDraftText)
                return DraftTransitionResult(
                    nextActiveKey = newKey,
                    nextDraftText = currentDraftText,
                    preserveSelection = true,
                    updatedDrafts = drafts,
                    keysToPersist = persist,
                    didSwitchConversation = false,
                    clearPendingReloadReset = !isTransientConversationKey(newKey)
                )
            }
            val (restored, migratedFrom) = findSavedDraftForConversation(newKey, fallbackKey, drafts)
            if (restored.isNotEmpty() && migratedFrom != null && migratedFrom != newKey) {
                putDraft(newKey, restored)
                putDraft(migratedFrom, "")
            }
            return DraftTransitionResult(
                nextActiveKey = newKey,
                nextDraftText = restored,
                preserveSelection = false,
                updatedDrafts = drafts,
                keysToPersist = persist,
                didSwitchConversation = false,
                clearPendingReloadReset = !isTransientConversationKey(newKey)
            )
        }

        // 3. Involuntary key change without user navigation or page-reload reset
        // (layout shift, orientation/foldable resize, "new:..." -> "id:...", "conv:..." -> "id:...", or auto-titling)
        val isGenuineSwitch = incomingState.isUserNavigation || pendingReloadReset
        if (!isGenuineSwitch) {
            if (currentDraftText.isNotEmpty()) {
                val shouldMoveRatherThanCopy = activeKey.startsWith("new:") ||
                    activeKey.startsWith("url:") ||
                    (activeKey.startsWith("conv:") && newKey.startsWith("id:"))
                if (shouldMoveRatherThanCopy) {
                    putDraft(activeKey, "")
                } else {
                    putDraft(activeKey, currentDraftText)
                }
                putDraft(newKey, currentDraftText)
                return DraftTransitionResult(
                    nextActiveKey = newKey,
                    nextDraftText = currentDraftText,
                    preserveSelection = true,
                    updatedDrafts = drafts,
                    keysToPersist = persist,
                    didSwitchConversation = false,
                    clearPendingReloadReset = false
                )
            } else {
                val (restored, migratedFrom) = findSavedDraftForConversation(newKey, fallbackKey, drafts)
                if (restored.isNotEmpty() && migratedFrom != null && migratedFrom != newKey) {
                    putDraft(newKey, restored)
                    putDraft(migratedFrom, "")
                }
                return DraftTransitionResult(
                    nextActiveKey = newKey,
                    nextDraftText = restored,
                    preserveSelection = restored.isEmpty(),
                    updatedDrafts = drafts,
                    keysToPersist = persist,
                    didSwitchConversation = false,
                    clearPendingReloadReset = false
                )
            }
        }

        // 4. Genuine conversation switch (explicit user navigation or post-reload screen change)
        putDraft(activeKey, currentDraftText)
        val (restored, migratedFrom) = findSavedDraftForConversation(newKey, fallbackKey, drafts)
        if (restored.isNotEmpty() && migratedFrom != null && migratedFrom != newKey) {
            putDraft(newKey, restored)
            putDraft(migratedFrom, "")
        }
        return DraftTransitionResult(
            nextActiveKey = newKey,
            nextDraftText = restored,
            preserveSelection = false,
            updatedDrafts = drafts,
            keysToPersist = persist,
            didSwitchConversation = true,
            clearPendingReloadReset = !isTransientConversationKey(newKey)
        )
    }

    fun computeRemainingDraftAfterSend(
        currentDraft: String,
        sentDraft: String?
    ): String {
        if (sentDraft == null || currentDraft == sentDraft) return ""
        if (sentDraft.isNotEmpty() && currentDraft.startsWith(sentDraft)) {
            return currentDraft.substring(sentDraft.length).trimStart('\n')
        }
        return currentDraft
    }
}
