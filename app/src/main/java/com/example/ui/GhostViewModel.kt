package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.storage.FileSortOrder
import com.example.core.storage.NativeDirEntry
import com.example.core.storage.NativeDirListing
import com.example.core.storage.ScanProgress
import com.example.data.local.database.ActivityLogEntity
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.DocumentIntelligenceEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.data.local.database.MemoryNoteEntity
import com.example.data.local.database.PendingOperationEntity
import com.example.data.local.database.WorkflowEntity
import com.example.data.local.database.WorkflowRunEntity
import com.example.data.local.preferences.GhostUserPrefs
import com.example.data.repository.GhostRepository
import com.example.core.jarvis.CuriosityEngine
import com.example.core.jarvis.PendingAction
import com.example.core.jarvis.TtsVoiceInfo
import com.example.core.storage.RootOverlapWarning
import com.example.core.storage.SafPathMatcher
import com.example.core.search.WebSearchResponse
import com.example.data.local.database.JarvisMemoryEntity
import com.example.data.local.database.ReminderEntity
import com.example.data.local.database.SearchHistoryEntity
import com.example.core.jarvis.AutomationApp
import com.example.core.jarvis.AutomationPlan
import com.example.core.jarvis.CapabilityHealthReport
import com.example.core.jarvis.CapabilityUpdatesEngine
import com.example.core.jarvis.GhostAccessibilityService
import com.example.core.jarvis.SelfStateSnapshot
import com.example.core.jarvis.ThinkingSystem
import com.example.data.local.database.AppPolicyEntity
import com.example.data.local.database.AutomationLogEntity
import com.example.data.local.database.AutomationRecipeEntity
import com.example.data.local.database.SelfReportEntity
import com.example.data.local.database.SkillEntity
import com.example.data.local.database.SkillProposalEntity
import com.example.data.local.database.StandingGoalEntity
import com.example.data.local.database.TerminalLogEntity
import com.example.data.local.database.ThoughtLogEntity
import com.example.domain.model.AgentPipelineStage
import com.example.domain.model.CuriosityQuestion
import com.example.domain.model.DailyBrief
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.DocAnswerResult
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.HealthSnapshot
import com.example.domain.model.JarvisSandboxEntry
import com.example.domain.model.LlamaDiagnosticConfig
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.StorageBreakdownItem
import com.example.domain.model.VoiceCapabilityStatus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class GhostTab(val route: String, val label: String) {
    HOME("home", "HOME"),
    FILES("files", "FILES"),
    BRAIN("brain", "BRAIN"),
    WORKFLOWS("workflows", "FLOWS"),
    MEMORY("memory", "MEMORY"),
    ACTIVITY("activity", "LOG"),
    SETTINGS("settings", "CONFIG"),
}

enum class JarvisOverlay {
    NONE,
    SKILLS,
    TERMINAL,
    SELF_REPORT,
    HEALTH,
    CAPABILITIES,
    THOUGHTS,
    AUTOMATION,
}

class GhostViewModel(private val repo: GhostRepository) : ViewModel() {

    private val _selectedTab = MutableStateFlow(GhostTab.HOME)
    val selectedTab: StateFlow<GhostTab> = _selectedTab.asStateFlow()

    private val _activeDocument = MutableStateFlow<DocumentIntelligenceEntity?>(null)
    val activeDocument: StateFlow<DocumentIntelligenceEntity?> = _activeDocument.asStateFlow()

    private val _docAnswer = MutableStateFlow<DocAnswerResult?>(null)
    val docAnswer: StateFlow<DocAnswerResult?> = _docAnswer.asStateFlow()

    private val _showModelSetup = MutableStateFlow(false)
    val showModelSetup: StateFlow<Boolean> = _showModelSetup.asStateFlow()

    private val _isBusyDoc = MutableStateFlow(false)
    val isBusyDoc: StateFlow<Boolean> = _isBusyDoc.asStateFlow()

    private val _hardware = MutableStateFlow(repo.getHardwareSnapshot())
    val hardware: StateFlow<DeviceHardwareSnapshot> = _hardware.asStateFlow()

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toast: SharedFlow<String> = _toast.asSharedFlow()

    val ttsSpeaking: StateFlow<Boolean> = repo.jarvis.voice.ttsSpeaking
    val sttListening: StateFlow<Boolean> = repo.jarvis.voice.sttListening
    val sttPartialText: StateFlow<String> = repo.jarvis.voice.sttPartialText
    val availableVoices: StateFlow<List<TtsVoiceInfo>> = repo.jarvis.voice.availableVoices
    val dndWarning: StateFlow<String?> = repo.jarvis.voice.dndWarning
    val ttsBanglaAvailable: StateFlow<Boolean> = repo.jarvis.voice.ttsBanglaAvailable
    val prefillBenchmarks: StateFlow<Map<String, String>> = repo.prefillBenchmarks
    val pendingAction: StateFlow<PendingAction?> = repo.pendingAction
    val overlappingRoots: StateFlow<List<RootOverlapWarning>> = repo.overlappingRoots
    val webSearchResults: StateFlow<Map<String, WebSearchResponse>> = repo.webSearchResults
    val searchHistory: StateFlow<List<SearchHistoryEntity>> =
        repo.searchHistory.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchKeyStatus = MutableStateFlow(
        mapOf(
            "brave" to repo.hasSearchApiKey("brave"),
            "tavily" to repo.hasSearchApiKey("tavily"),
            "serper" to repo.hasSearchApiKey("serper"),
        )
    )
    val searchKeyStatus: StateFlow<Map<String, Boolean>> = _searchKeyStatus.asStateFlow()

    val folders: StateFlow<List<AuthorizedFolderEntity>> =
        repo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val files: StateFlow<List<IndexedFileEntity>> =
        repo.files.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val uniqueFiles: StateFlow<List<IndexedFileEntity>> =
        combine(repo.files) { arr -> SafPathMatcher.dedupeCanonicalFiles(arr[0]) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documents: StateFlow<List<DocumentIntelligenceEntity>> =
        repo.documents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val operations: StateFlow<List<PendingOperationEntity>> =
        repo.operations.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingOperations: StateFlow<List<PendingOperationEntity>> =
        repo.pendingOperations.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingCount: StateFlow<Int> =
        repo.pendingCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val executedCount: StateFlow<Int> =
        repo.executedCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val workflows: StateFlow<List<WorkflowEntity>> =
        repo.workflows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val workflowRuns: StateFlow<List<WorkflowRunEntity>> =
        repo.workflowRuns.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logs: StateFlow<List<ActivityLogEntity>> =
        repo.logs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<MemoryNoteEntity>> =
        repo.notes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val commands: StateFlow<List<CommandMessageEntity>> =
        repo.commands.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userPrefs: StateFlow<GhostUserPrefs> =
        repo.userPrefs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GhostUserPrefs())

    val modelState: StateFlow<ModelRuntimeState> = repo.modelState
    val pipelineStage: StateFlow<AgentPipelineStage> = repo.pipelineStage
    val isScanning: StateFlow<Boolean> = repo.isScanning
    val activeScanMessage: StateFlow<String?> = repo.activeScanMessage
    val scanProgress: StateFlow<ScanProgress?> = repo.scanProgress
    val allFilesAccessGranted: StateFlow<Boolean> = repo.allFilesAccessGranted
    val nativeDirListing: StateFlow<NativeDirListing?> = repo.nativeDirListing
    val nativeSortOrder: StateFlow<FileSortOrder> = repo.nativeSortOrder
    val streamingChatMessage: StateFlow<CommandMessageEntity?> = repo.streamingChatMessage

    private var activeScanJob: Job? = null

    val duplicates: StateFlow<List<DuplicateGroup>> =
        repo.duplicateGroups.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val storageBreakdown: StateFlow<List<StorageBreakdownItem>> =
        repo.storageBreakdown.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Jarvis State ---
    private val _jarvisOverlay = MutableStateFlow(JarvisOverlay.NONE)
    val jarvisOverlay: StateFlow<JarvisOverlay> = _jarvisOverlay.asStateFlow()

    private val _dailyBrief = MutableStateFlow<DailyBrief?>(null)
    val dailyBrief: StateFlow<DailyBrief?> = _dailyBrief.asStateFlow()

    private val _healthSnapshot = MutableStateFlow<HealthSnapshot?>(null)
    val healthSnapshot: StateFlow<HealthSnapshot?> = _healthSnapshot.asStateFlow()

    private val _sandboxCwd = MutableStateFlow("")
    val sandboxCwd: StateFlow<String> = _sandboxCwd.asStateFlow()

    private val _sandboxEntries = MutableStateFlow<List<JarvisSandboxEntry>>(emptyList())
    val sandboxEntries: StateFlow<List<JarvisSandboxEntry>> = _sandboxEntries.asStateFlow()

    val jarvisMemories: StateFlow<List<JarvisMemoryEntity>> =
        repo.jarvisMemories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val skills: StateFlow<List<SkillEntity>> =
        repo.skills.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val skillProposals: StateFlow<List<SkillProposalEntity>> =
        repo.skillProposals.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selfReports: StateFlow<List<SelfReportEntity>> =
        repo.selfReports.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val terminalLogs: StateFlow<List<TerminalLogEntity>> =
        repo.terminalLogs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> =
        repo.reminders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val thoughtLogs: StateFlow<List<ThoughtLogEntity>> =
        repo.thoughtLogs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val standingGoals: StateFlow<List<StandingGoalEntity>> =
        repo.standingGoals.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val automationLogs: StateFlow<List<AutomationLogEntity>> =
        repo.automationLogs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appPolicies: StateFlow<List<AppPolicyEntity>> =
        repo.appPolicies.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val automationRecipes: StateFlow<List<AutomationRecipeEntity>> =
        repo.automationRecipes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val accessibilityConnected: StateFlow<Boolean> = GhostAccessibilityService.connected
    val activeScreenPackage: StateFlow<String> = GhostAccessibilityService.activePackage
    val lastScreenSummary: StateFlow<List<String>> = GhostAccessibilityService.lastScreenSummary
    val lastSensitiveStop: StateFlow<String?> = GhostAccessibilityService.lastSensitiveStop
    val activeAutomationPlan: StateFlow<AutomationPlan?> = GhostAccessibilityService.activePlan
    val automationDebugLog: StateFlow<List<String>> = GhostAccessibilityService.debugLog
    val detectedAutomationChoices: StateFlow<List<String>> = GhostAccessibilityService.detectedChoices
    val activePlayerState: StateFlow<String> = GhostAccessibilityService.activePlayerState
    val isRecordingRecipe: StateFlow<Boolean> = GhostAccessibilityService.isRecordingRecipe
    val recordedRecipeSteps: StateFlow<List<String>> = GhostAccessibilityService.recordedSteps
    val floatingOrbEnabled: StateFlow<Boolean> = GhostAccessibilityService.orbEnabled
    val jarvisOrbState: StateFlow<String> = GhostAccessibilityService.orbState

    private val _capabilityHealthReport = MutableStateFlow<CapabilityHealthReport?>(null)
    val capabilityHealthReport: StateFlow<CapabilityHealthReport?> = _capabilityHealthReport.asStateFlow()

    private val _selfState = MutableStateFlow(SelfStateSnapshot("unknown", "unknown", "no recent decision", 0, "unchecked"))
    val selfState: StateFlow<SelfStateSnapshot> = _selfState.asStateFlow()

    private val _nightReport = MutableStateFlow("")
    val nightReport: StateFlow<String> = _nightReport.asStateFlow()

    val curiosityQuestion: StateFlow<CuriosityQuestion?> = combine(jarvisMemories, userPrefs) { mems, prefs ->
        val known = mems.map { it.memoryKey }.toSet()
        val skipped = prefs.skippedCuriosityCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        CuriosityEngine.nextDeepQuestion(known, skipped)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            repo.initialize()
            refreshHardware()
            refreshDailyBrief()
            browseSandboxDir("")
        }
    }

    fun selectTab(tab: GhostTab) {
        _selectedTab.value = tab
    }

    fun refreshHardware() {
        _hardware.value = repo.getHardwareSnapshot()
    }

    fun completeOnboarding() {
        viewModelScope.launch { repo.preferences.setOnboardingCompleted(true) }
    }

    fun onFolderPicked(uri: Uri) {
        viewModelScope.launch {
            val res = repo.authorizeFolder(uri)
            res.onSuccess { emitToast("Authorized folder: ${it.displayName}") }
                .onFailure { emitToast("Permission failed: ${it.message}") }
        }
    }

    fun revokeFolder(folder: AuthorizedFolderEntity) {
        viewModelScope.launch {
            repo.revokeFolder(folder)
            emitToast("Revoked access: ${folder.displayName}")
        }
    }

    fun refreshAllFilesAccess() {
        viewModelScope.launch {
            repo.refreshAllFilesAccess()
            refreshHardware()
        }
    }

    fun browseNativeDir(path: String) {
        viewModelScope.launch { repo.browseNativeDir(path) }
    }

    fun navigateUpNative() {
        viewModelScope.launch { repo.navigateUpNative() }
    }

    fun setNativeSortOrder(order: FileSortOrder) {
        viewModelScope.launch { repo.setNativeSortOrder(order) }
    }

    fun inspectAndExtractNativeEntry(entry: NativeDirEntry) {
        if (entry.isDirectory) return
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = null
            val indexed = repo.ensureIndexedForNativeEntry(entry)
            val existing = documents.value.find { it.fileId == indexed.id }
            val doc = existing ?: repo.extractDocument(indexed)
            _activeDocument.value = doc
            _isBusyDoc.value = false
        }
    }

    fun proposeRenameNative(entry: NativeDirEntry, newName: String) {
        viewModelScope.launch {
            repo.proposeRenameFromNative(entry, newName)
            emitToast("Queued L3 rename proposal for approval.")
        }
    }

    fun proposeDeleteNative(entry: NativeDirEntry) {
        viewModelScope.launch {
            repo.proposeDeleteFromNative(entry)
            emitToast("Queued L4 delete confirmation in LOG > APPROVALS.")
        }
    }

    fun scanAllFolders() {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            repo.scanAllFolders()
            refreshHardware()
        }
    }

    fun scanFolder(id: Long) {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            repo.scanFolderById(id)
            refreshHardware()
        }
    }

    fun cancelScan() {
        activeScanJob?.cancel()
        activeScanJob = null
        emitToast("Cancelling scan...")
    }

    fun inspectAndExtractFile(file: IndexedFileEntity) {
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = null
            val existing = documents.value.find { it.fileId == file.id }
            val doc = existing ?: repo.extractDocument(file)
            _activeDocument.value = doc
            _isBusyDoc.value = false
        }
    }

    fun reExtractDocument(file: IndexedFileEntity) {
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = null
            val doc = repo.extractDocument(file)
            _activeDocument.value = doc
            _isBusyDoc.value = false
        }
    }

    fun openDocumentEntity(doc: DocumentIntelligenceEntity) {
        _docAnswer.value = null
        _activeDocument.value = doc
    }

    fun closeDocumentViewer() {
        _activeDocument.value = null
        _docAnswer.value = null
    }

    fun askQuestionOnActiveDoc(question: String) {
        val doc = _activeDocument.value ?: return
        viewModelScope.launch {
            _isBusyDoc.value = true
            _docAnswer.value = repo.askDocumentQuestion(doc, question)
            _isBusyDoc.value = false
        }
    }

    fun submitCommand(command: String) {
        viewModelScope.launch { repo.submitCommand(command) }
    }

    fun clearCommands() {
        viewModelScope.launch { repo.clearCommands() }
    }

    fun reportWrongRoute(
        originalUserPrompt: String,
        message: CommandMessageEntity,
        expectedRoute: com.example.core.jarvis.ChatRouteType,
    ) {
        viewModelScope.launch {
            repo.reportWrongRoute(originalUserPrompt, message, expectedRoute)
            emitToast("Saved correction (${expectedRoute.label}). Reflection can draft a rule.")
        }
    }

    fun proposeRename(file: IndexedFileEntity, newName: String) {
        viewModelScope.launch {
            repo.proposeRename(file, newName)
            emitToast("Queued L3 rename proposal for approval.")
        }
    }

    fun proposeDelete(file: IndexedFileEntity) {
        viewModelScope.launch {
            repo.proposeDelete(file)
            emitToast("Queued L4 delete confirmation in LOG > APPROVALS.")
        }
    }

    fun approveOperation(op: PendingOperationEntity, extraL4Confirmed: Boolean = false) {
        viewModelScope.launch {
            val out = repo.approveAndExecute(op, extraL4Confirmed)
            emitToast(out.message)
        }
    }

    fun rejectOperation(op: PendingOperationEntity) {
        viewModelScope.launch {
            repo.rejectOperation(op)
            emitToast("Rejected: ${op.title}")
        }
    }

    fun rollbackOperation(op: PendingOperationEntity) {
        viewModelScope.launch {
            val out = repo.rollbackOperation(op)
            emitToast(out.message)
        }
    }

    fun saveWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch {
            repo.saveWorkflow(wf)
            emitToast("Saved workflow: ${wf.name}")
        }
    }

    fun toggleWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch { repo.toggleWorkflow(wf) }
    }

    fun runWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch {
            val run = repo.runWorkflow(wf)
            emitToast("${wf.name}: ${run.status} (${run.itemsAffected} affected)")
        }
    }

    fun deleteWorkflow(wf: WorkflowEntity) {
        viewModelScope.launch { repo.deleteWorkflow(wf) }
    }

    fun addNote(title: String, content: String, tags: String) {
        viewModelScope.launch {
            repo.addMemoryNote(title, content, tags)
            emitToast("Saved memory note.")
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repo.deleteMemoryNote(id) }
    }

    fun deleteDocumentMemory(id: Long) {
        viewModelScope.launch { repo.deleteDocumentMemory(id) }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repo.clearLogs()
            emitToast("Activity log cleared.")
        }
    }

    fun openModelSetup() {
        refreshHardware()
        _showModelSetup.value = true
    }

    fun closeModelSetup() {
        _showModelSetup.value = false
    }

    fun copyModelToInternal() {
        viewModelScope.launch {
            repo.copyCurrentModelToInternal()
                .onSuccess { emitToast("Model copied to app-private storage.") }
                .onFailure { emitToast(it.message ?: "Copy failed.") }
            refreshHardware()
        }
    }

    fun onModelPicked(uri: Uri) {
        viewModelScope.launch {
            repo.selectModelUri(uri)
            emitToast(repo.modelState.value.statusDetail)
        }
    }

    fun loadModel() {
        viewModelScope.launch {
            val res = repo.llmProvider.loadModel()
            res.onSuccess { emitToast("Local GGUF model loaded.") }
                .onFailure { emitToast(it.message ?: "Unable to load model.") }
            refreshHardware()
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            repo.llmProvider.unloadModel()
            emitToast("Model unloaded · RAM released.")
            refreshHardware()
        }
    }

    private val _smokeTestOutput = MutableStateFlow("")
    val smokeTestOutput: StateFlow<String> = _smokeTestOutput.asStateFlow()

    private val _smokeTestLabel = MutableStateFlow("")
    val smokeTestLabel: StateFlow<String> = _smokeTestLabel.asStateFlow()

    private val _smokeTestRunning = MutableStateFlow(false)
    val smokeTestRunning: StateFlow<Boolean> = _smokeTestRunning.asStateFlow()

    fun cancelInference() {
        repo.llmProvider.cancelGeneration()
    }

    fun updateDiagnosticConfig(config: LlamaDiagnosticConfig) {
        viewModelScope.launch {
            repo.updateDiagnosticConfig(config)
        }
    }

    fun reloadModelWithConfig(config: LlamaDiagnosticConfig) {
        if (_smokeTestRunning.value) return
        viewModelScope.launch {
            _smokeTestOutput.value = ""
            _smokeTestLabel.value = "RELOAD (${config.shortLabel()})"
            val res = repo.reloadModelWithDiagnosticConfig(config)
            res.onSuccess { emitToast("Reloaded: ${config.shortLabel()}") }
                .onFailure { emitToast(it.message ?: "Reload failed.") }
            refreshHardware()
        }
    }

    fun runDecode1Test() = runDiagnosticGeneration(
        label = "DECODE-1 (4-tok → 1-tok)",
        prompt = "2 + 2 =",
        maxTokens = 1,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = false,
    )

    fun runRawCompletionTest() = runDiagnosticGeneration(
        label = "RAW COMPLETION (no template)",
        prompt = "The capital of Bangladesh is",
        maxTokens = 32,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = false,
    )

    fun runModelSmokeTest() = runDiagnosticGeneration(
        label = "CHAT SMOKE (2 + 2)",
        prompt = "Answer in one short sentence: What is 2 + 2?",
        maxTokens = 48,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = true,
    )

    fun runBanglaTest() = runDiagnosticGeneration(
        label = "BANGLA TEST",
        prompt = "বাংলাদেশের রাজধানী কী? এক বাক্যে উত্তর দাও।",
        maxTokens = 64,
        temperature = 0.7f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = true,
    )

    fun runLongCancelTest() = runDiagnosticGeneration(
        label = "LONG (CANCEL TEST)",
        prompt = "Write a detailed numbered list of 20 practical tips to organize files on an Android phone.",
        maxTokens = 256,
        temperature = 0.7f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = true,
    )

    fun runWatchdogOversizedTest() = runDiagnosticGeneration(
        label = "WATCHDOG (OVERSIZED)",
        prompt = List(1300) { "token" }.joinToString(" "),
        maxTokens = 16,
        temperature = 0.0f,
        topP = 0.9f,
        topK = 40,
        useChatTemplate = false,
    )

    private fun runDiagnosticGeneration(
        label: String,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        useChatTemplate: Boolean,
    ) {
        if (_smokeTestRunning.value) return
        viewModelScope.launch {
            _smokeTestRunning.value = true
            _smokeTestLabel.value = label
            _smokeTestOutput.value = ""
            val sb = StringBuilder()
            val startMs = System.currentTimeMillis()
            var lastUiEmitMs = 0L
            var tokenCount = 0
            try {
                repo.llmProvider.generateStream(
                    prompt = prompt,
                    maxTokens = maxTokens,
                    temperature = temperature,
                    topP = topP,
                    topK = topK,
                    useChatTemplate = useChatTemplate,
                ).collect { piece ->
                    tokenCount++
                    sb.append(piece)
                    val now = System.currentTimeMillis()
                    if (tokenCount == 1 || (now - lastUiEmitMs) >= 50L) {
                        lastUiEmitMs = now
                        _smokeTestOutput.value = sb.toString()
                    }
                }
                val runtimeAfter = repo.modelState.value
                val finalText = sb.toString()
                if (runtimeAfter.genPhase == "CANCELLED") {
                    _smokeTestOutput.value = if (finalText.isNotBlank()) "$finalText\n\n[cancelled]" else "[cancelled before first token]"
                    emitToast("$label cancelled ($tokenCount chunks kept).")
                } else {
                    _smokeTestOutput.value = finalText
                    val sec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000f
                    val tps = if (runtimeAfter.lastTokensPerSec > 0f) runtimeAfter.lastTokensPerSec else if (tokenCount > 0) tokenCount / sec else 0f
                    val ttftPart = if (runtimeAfter.lastTtftMs >= 0L) " · TTFT ${runtimeAfter.lastTtftMs}ms" else ""
                    val summary = if (runtimeAfter.genTokenCount > 0 || tokenCount > 0) {
                        "$label OK: ${runtimeAfter.genTokenCount}T (${String.format(java.util.Locale.US, "%.1f", tps)} tok/s$ttftPart)"
                    } else {
                        "$label returned 0 tokens."
                    }
                    if (runtimeAfter.lastTtftMs >= 0L) {
                        val cfg = runtimeAfter.diagConfig
                        repo.recordPrefillBenchmark(
                            label = "$label · b/ub=${cfg.batchSize}/${cfg.ubatchSize}",
                            ttftMs = runtimeAfter.lastTtftMs,
                            tokPerSec = tps,
                        )
                    }
                    emitToast(summary)
                }
            } catch (t: Throwable) {
                val partial = sb.toString()
                val errLine = "ERROR: ${t.message ?: t.javaClass.simpleName}"
                _smokeTestOutput.value = if (partial.isNotBlank()) "$partial\n\n$errLine" else errLine
                emitToast(t.message ?: "$label failed.")
            } finally {
                _smokeTestRunning.value = false
                refreshHardware()
            }
        }
    }

    fun updateInferenceConfig(contextLength: Int, threads: Int, keepLoaded: Boolean) {
        viewModelScope.launch {
            repo.updateInferenceConfig(contextLength, threads, keepLoaded)
            emitToast("Inference config updated (ctx=$contextLength, thr=$threads).")
        }
    }

    fun updateWatcherConfig(enabled: Boolean, intervalMinutes: Int) {
        viewModelScope.launch {
            repo.updateWatcherConfig(enabled, intervalMinutes)
            emitToast(if (enabled) "Watcher enabled (${intervalMinutes}m)." else "Watcher disabled.")
        }
    }

    fun updateSecurityConfig(strictApproval: Boolean, notifications: Boolean) {
        viewModelScope.launch { repo.updateSecurityConfig(strictApproval, notifications) }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            repo.exportBackupToUri(uri)
                .onSuccess { emitToast("Backup exported ($it bytes).") }
                .onFailure { emitToast("Backup failed: ${it.message}") }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            repo.importBackupFromUri(uri)
                .onSuccess { emitToast("Restored $it memory record(s).") }
                .onFailure { emitToast("Restore failed: ${it.message}") }
        }
    }

    // --- Jarvis UI Actions ---

    fun openJarvisOverlay(overlay: JarvisOverlay) {
        _jarvisOverlay.value = overlay
        when (overlay) {
            JarvisOverlay.HEALTH -> refreshHealthSnapshot()
            JarvisOverlay.TERMINAL -> browseSandboxDir(_sandboxCwd.value)
            JarvisOverlay.CAPABILITIES -> runCapabilityHealthCheck()
            JarvisOverlay.THOUGHTS -> refreshSelfState()
            else -> Unit
        }
    }

    fun closeJarvisOverlay() {
        _jarvisOverlay.value = JarvisOverlay.NONE
        refreshDailyBrief()
    }

    fun refreshDailyBrief() {
        viewModelScope.launch {
            runCatching { _dailyBrief.value = repo.buildDailyBrief() }
        }
    }

    fun refreshHealthSnapshot() {
        viewModelScope.launch {
            refreshHardware()
            runCatching { _healthSnapshot.value = repo.buildHealthSnapshot() }
        }
    }

    fun saveJarvisMemory(category: String, key: String, value: String, source: String = "owner entry") {
        viewModelScope.launch {
            repo.saveJarvisMemory(category, key, value, source)
            emitToast("Saved memory '$key'.")
        }
    }

    fun deleteJarvisMemory(id: Long) {
        viewModelScope.launch { repo.deleteJarvisMemory(id) }
    }

    fun deleteJarvisMemoryByKey(key: String) {
        viewModelScope.launch {
            repo.deleteJarvisMemoryByKey(key)
            emitToast("Deleted memory '$key'.")
        }
    }

    fun wipeJarvisMemories() {
        viewModelScope.launch {
            repo.wipeJarvisMemories()
            emitToast("All Jarvis personal memories wiped.")
        }
    }

    fun setOnlineSearchConfig(
        enabled: Boolean? = null,
        safeSearch: Boolean? = null,
        provider: String? = null,
        cacheWindowMinutes: Int? = null,
    ) {
        viewModelScope.launch {
            repo.setOnlineSearchConfig(enabled, safeSearch, provider, cacheWindowMinutes)
            enabled?.let {
                emitToast(if (it) "Online Search ENABLED (opt-in)." else "Online Search OFF (offline mode).")
            }
        }
    }

    fun saveSearchApiKey(provider: String, key: String) {
        repo.saveSearchApiKey(provider, key)
        _searchKeyStatus.value = _searchKeyStatus.value + (provider.lowercase() to repo.hasSearchApiKey(provider))
        emitToast(if (key.isBlank()) "Removed $provider key." else "Saved encrypted $provider API key.")
    }

    fun clearSearchApiKeys() {
        repo.clearSearchApiKeys()
        _searchKeyStatus.value = mapOf("brave" to false, "tavily" to false, "serper" to false)
        emitToast("All stored search API keys cleared.")
    }

    fun clearSearchHistoryAndCache() {
        viewModelScope.launch {
            repo.clearSearchHistoryAndCache()
            emitToast("Search history & cache cleared.")
        }
    }

    fun refreshOnlineSearch(query: String) {
        viewModelScope.launch {
            repo.runOnlineSearch(rawQuery = query, forceRefresh = true)
        }
    }

    fun openBrowserUrl(url: String) {
        repo.openBrowserUrl(url)
            .onFailure { emitToast(it.message ?: "Could not open URL.") }
    }

    fun saveWebResultToMemory(title: String, url: String, snippet: String) {
        viewModelScope.launch {
            repo.saveWebResultToMemory(title, url, snippet)
            emitToast("Saved online source to local memory.")
        }
    }

    fun setPrayerLocation(lat: Double, lon: Double, label: String) {
        viewModelScope.launch {
            repo.setPrayerLocation(lat, lon, label)
            emitToast("Prayer time location set: $label")
        }
    }

    fun handleCapabilityAction(actionId: String) {
        when (actionId) {
            "open_terminal" -> openJarvisOverlay(JarvisOverlay.TERMINAL)
            "open_skills" -> openJarvisOverlay(JarvisOverlay.SKILLS)
            "open_self_report" -> openJarvisOverlay(JarvisOverlay.SELF_REPORT)
            "open_capabilities" -> openJarvisOverlay(JarvisOverlay.CAPABILITIES)
            "open_thoughts" -> openJarvisOverlay(JarvisOverlay.THOUGHTS)
            "open_automation" -> openJarvisOverlay(JarvisOverlay.AUTOMATION)
            "open_model_setup" -> openModelSetup()
            "open_settings" -> selectTab(GhostTab.SETTINGS)
            "open_files" -> selectTab(GhostTab.FILES)
            "ask_about_me" -> submitCommand("what do you know about me")
            "action_propose_skill" -> viewModelScope.launch {
                val p = repo.proposeSkillFromFailures()
                emitToast("Drafted proposal: ${p.title}")
                openJarvisOverlay(JarvisOverlay.SKILLS)
            }
        }
    }

    fun saveCuriosityAnswer(question: CuriosityQuestion, answer: String) {
        saveJarvisMemory(question.category.name, question.memoryKey, answer, source = "curiosity prompt (confirmed)")
    }

    fun skipCuriosityQuestion(key: String) {
        viewModelScope.launch { repo.skipCuriosityQuestion(key) }
    }

    fun addReminder(title: String) {
        viewModelScope.launch {
            repo.addReminder(title)
            refreshDailyBrief()
            emitToast("Reminder saved.")
        }
    }

    fun toggleReminder(id: Long, done: Boolean) {
        viewModelScope.launch {
            repo.toggleReminder(id, done)
            refreshDailyBrief()
        }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch {
            repo.deleteReminder(id)
            refreshDailyBrief()
        }
    }

    fun browseSandboxDir(relativePath: String) {
        _sandboxCwd.value = relativePath
        _sandboxEntries.value = repo.listSandboxDir(relativePath)
    }

    fun runTerminalCommand(command: String) {
        viewModelScope.launch {
            val res = repo.runTerminalCommand(command, _sandboxCwd.value)
            browseSandboxDir(_sandboxCwd.value)
            if (res.status == "BLOCKED_APPROVAL") {
                emitToast("Command blocked — queued in APPROVALS.")
            }
        }
    }

    fun clearTerminalLogs() {
        viewModelScope.launch { repo.clearTerminalLogs() }
    }

    fun runReflectionNow() {
        viewModelScope.launch {
            val res = repo.runReflectionCycle("MANUAL")
            emitToast("Self-report saved (${res.newProposals.size} proposal(s)).")
        }
    }

    fun setReflectionSchedule(enabled: Boolean) {
        viewModelScope.launch {
            repo.setReflectionSchedule(enabled)
            emitToast(if (enabled) "Nightly reflection scheduled (charging)." else "Nightly reflection disabled.")
        }
    }

    fun testSkill(skill: SkillEntity) {
        viewModelScope.launch {
            val details = repo.testSkill(skill)
            emitToast(details.lines().firstOrNull() ?: "Skill test complete.")
        }
    }

    fun proposeSkillEdit(skill: SkillEntity, note: String) {
        viewModelScope.launch {
            val p = repo.proposeSkillEdit(skill, note)
            emitToast("Drafted proposal: ${p.title}")
        }
    }

    fun approveSkillProposal(proposal: SkillProposalEntity) {
        viewModelScope.launch {
            repo.approveSkillProposal(proposal)
                .onSuccess { emitToast(it) }
                .onFailure { emitToast("Blocked: ${it.message}") }
        }
    }

    fun rejectSkillProposal(proposal: SkillProposalEntity) {
        viewModelScope.launch {
            repo.rejectSkillProposal(proposal)
            emitToast("Rejected proposal (remembered so it won't repeat).")
        }
    }

    fun rollbackSkill(skill: SkillEntity) {
        viewModelScope.launch {
            repo.rollbackSkill(skill)
                .onSuccess { emitToast(it) }
                .onFailure { emitToast(it.message ?: "Rollback unavailable.") }
        }
    }

    fun getVoiceStatus(): VoiceCapabilityStatus = repo.getVoiceStatus()

    fun toggleTtsMute() {
        viewModelScope.launch {
            val next = !userPrefs.value.ttsMuted
            repo.setTtsMuted(next)
            emitToast(if (next) "Jarvis voice OFF." else "Jarvis voice ON.")
        }
    }

    fun stopSpeaking() {
        repo.stopSpeaking()
        emitToast("Stopped speaking.")
    }

    fun stopListening() {
        repo.stopListening()
    }

    fun updateVoicePrefs(
        voiceEn: String? = null,
        voiceBn: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        sttLocale: String? = null,
    ) {
        viewModelScope.launch {
            repo.updateVoicePrefs(voiceEn, voiceBn, rate, pitch, sttLocale)
        }
    }

    fun auditionVoice(voiceName: String, sampleLang: String) {
        val warning = repo.auditionVoice(voiceName, sampleLang)
        if (!warning.isNullOrBlank()) {
            emitToast(warning)
        }
    }

    fun setVoiceVerdict(voiceName: String, verdict: String) {
        viewModelScope.launch {
            repo.setVoiceVerdict(voiceName, verdict)
            emitToast("Saved voice verdict: $verdict")
        }
    }

    fun resetVoiceDefaults() {
        viewModelScope.launch {
            repo.resetVoiceToJarvisDefaults()
            emitToast("Reset to Jarvis male default (en-GB preferred · pitch 0.85 · rate 0.95).")
        }
    }

    fun openSystemTtsSettings() {
        val ok = repo.openSystemTtsSettings()
        if (!ok) emitToast("Could not open Android TTS Settings on this device.")
    }

    fun approveMovePlanBatch(opIdsCsv: String) {
        viewModelScope.launch {
            val msg = repo.executeMovePlanBatch(opIdsCsv)
            emitToast(msg.lineSequence().firstOrNull() ?: "Move receipt recorded.")
        }
    }

    fun rejectMovePlanBatch(opIdsCsv: String) {
        viewModelScope.launch {
            repo.rejectMovePlanBatch(opIdsCsv)
            emitToast("Cancelled — 0 files moved.")
        }
    }

    fun undoMoveBatch(opIdsCsv: String) {
        viewModelScope.launch {
            val msg = repo.undoMoveBatch(opIdsCsv)
            emitToast(msg)
        }
    }

    fun getFolderPermissionLabel(treeUri: String): String = repo.getFolderPermissionLabel(treeUri)

    fun keepDeepestRootOnly(warning: RootOverlapWarning) {
        viewModelScope.launch {
            repo.keepDeepestRootOnly(warning)
            emitToast("Removed parent root '${warning.parentName}', kept '${warning.childName}'.")
        }
    }

    fun resumeParkedPendingAction() {
        viewModelScope.launch {
            repo.resumeParkedPendingAction()
        }
    }

    fun overridePlanItemLanguage(docUri: String, newCategory: String) {
        viewModelScope.launch {
            repo.overridePlanItemLanguage(docUri, newCategory)
        }
    }

    fun approveLanguagePlan(actionId: String) {
        viewModelScope.launch {
            val receipt = repo.executePendingLanguagePlan(actionId)
            emitToast(receipt.lineSequence().firstOrNull() ?: "Language organize receipt recorded.")
        }
    }

    fun rejectLanguagePlan(actionId: String) {
        viewModelScope.launch {
            repo.rejectPendingLanguagePlan(actionId)
            emitToast("Rejected plan — 0 files moved.")
        }
    }

    fun triggerPushToTalk() {
        if (repo.jarvis.voice.sttListening.value) {
            repo.stopListening()
            return
        }
        val localeMode = userPrefs.value.sttLocaleMode
        repo.jarvis.voice.startPushToTalk(
            localeMode = localeMode,
            onPartial = { /* exposed via sttPartialText flow */ },
            onResult = { spoken ->
                emitToast("Heard: $spoken")
                submitCommand(spoken)
            },
            onError = { err -> emitToast(err) },
        )
    }

    fun clearScratchCache() {
        viewModelScope.launch {
            val removed = repo.runMaintenanceClearScratch()
            refreshHealthSnapshot()
            emitToast("Cleared $removed temporary scratch file(s).")
        }
    }

    // --- Phase 4: Skill Registry & Builder ---

    fun toggleSkillEnabled(skill: SkillEntity, enabled: Boolean) {
        viewModelScope.launch {
            repo.toggleSkillEnabled(skill.id, enabled)
            emitToast("${skill.name}: ${if (enabled) "enabled" else "disabled"}.")
        }
    }

    fun deleteSkill(skill: SkillEntity) {
        viewModelScope.launch {
            repo.deleteSkill(skill.id)
            emitToast("Deleted skill '${skill.name}'.")
        }
    }

    fun createCustomSkillProposal(
        name: String,
        triggers: String,
        tool: String,
        guardian: String,
        tests: String,
    ) {
        viewModelScope.launch {
            val p = repo.createCustomSkillProposal(name, triggers, tool, guardian, tests)
            emitToast("Drafted ${p.lane} proposal: ${p.title}")
        }
    }

    // --- Phase 5: Capability Registry & Updates ---

    fun runCapabilityHealthCheck() {
        viewModelScope.launch {
            val prefs = userPrefs.value
            val disabled = prefs.disabledOptionalCapsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val report = CapabilityUpdatesEngine.runHealthCheck(
                onlineModeEnabled = prefs.onlineSearchEnabled,
                hasStorageAccess = folders.value.isNotEmpty() || allFilesAccessGranted.value,
                hasMicPermission = true,
                registeredToolNames = com.example.domain.model.JarvisToolRegistry.toolNames,
                disabledOptionalKeys = disabled,
                accessibilityEnabled = com.example.core.jarvis.GhostAccessibilityService.connected.value,
            )
            _capabilityHealthReport.value = report
        }
    }

    fun dismissNewCapabilitiesCard() {
        viewModelScope.launch {
            repo.setLastSeenRegistryVersion(CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION)
        }
    }

    fun toggleOptionalCap(key: String, enabled: Boolean) {
        viewModelScope.launch {
            repo.setOptionalCapEnabled(key, enabled)
            runCapabilityHealthCheck()
            emitToast("Capability '$key': ${if (enabled) "ON" else "OFF"}.")
        }
    }

    fun exportCapabilityPack(uri: Uri) {
        viewModelScope.launch {
            repo.exportCapabilityPackToUri(uri)
                .onSuccess { hash -> emitToast("Exported capability pack (SHA-256 $hash...).") }
                .onFailure { emitToast("Pack export failed: ${it.message}") }
        }
    }

    fun importCapabilityPack(uri: Uri) {
        viewModelScope.launch {
            repo.importCapabilityPackFromUri(uri)
                .onSuccess { emitToast(it) }
                .onFailure { emitToast("Pack rejected: ${it.message}") }
        }
    }

    // --- Phase 1 Accessibility ---

    fun toggleChatLargeFont() {
        viewModelScope.launch {
            val next = !userPrefs.value.chatLargeFont
            repo.setChatLargeFont(next)
            emitToast(if (next) "Large chat font ON." else "Standard chat font.")
        }
    }

    // --- Phase 6 & 6B: Reflection, Thoughts & Standing Goals ---

    fun refreshSelfState() {
        viewModelScope.launch {
            runCatching { _selfState.value = repo.buildSelfStateSnapshot(userPrefs.value) }
        }
    }

    fun toggleNightConsolidation(enabled: Boolean) {
        viewModelScope.launch {
            repo.setNightConsolidationEnabled(enabled)
            emitToast(if (enabled) "Night consolidation enabled (charging)." else "Night consolidation OFF.")
        }
    }

    fun runNightConsolidationNow() {
        viewModelScope.launch {
            val bat = repo.jarvis.device.readBattery()
            val pendingProps = skillProposals.value.count { it.status == "PENDING" }
            _nightReport.value = ThinkingSystem.formatNightConsolidationReport(
                enabled = userPrefs.value.nightConsolidationEnabled,
                isCharging = bat.isCharging,
                memoryCount = jarvisMemories.value.size,
                duplicateMemories = 0,
                thoughtCount = thoughtLogs.value.size,
                proposalCount = pendingProps,
                batteryPercent = bat.percent,
            )
            emitToast("Consolidation check complete.")
        }
    }

    fun addStandingGoal(title: String) {
        viewModelScope.launch {
            if (title.isNotBlank()) {
                repo.addStandingGoal(title.trim())
                emitToast("Added owner-approved standing goal.")
            }
        }
    }

    fun deleteStandingGoal(id: Long) {
        viewModelScope.launch { repo.deleteStandingGoal(id) }
    }

    fun deleteThought(id: Long) {
        viewModelScope.launch { repo.deleteThought(id) }
    }

    fun clearAllThoughts() {
        viewModelScope.launch {
            repo.clearAllThoughts()
            emitToast("Thought & Decision Log cleared.")
        }
    }

    // --- Phase 3 (v2.0): App Automation Controls ---

    fun toggleAppPolicy(app: AutomationApp, allowed: Boolean) {
        viewModelScope.launch {
            repo.setAppPolicyAllowed(app, allowed)
            emitToast("${app.displayName}: ${if (allowed) "ALLOWED" else "DENIED"} for automation.")
        }
    }

    fun submitAutomationPlan(plan: AutomationPlan, ownerApproved: Boolean, isFinalConfirm: Boolean = false) {
        viewModelScope.launch {
            val res = repo.submitAutomationPlan(plan, ownerApproved, isFinalConfirm)
            emitToast("${res.targetApp.displayName}: ${res.status}")
        }
    }

    fun confirmFinalAutomationTap(plan: AutomationPlan) {
        submitAutomationPlan(plan, ownerApproved = true, isFinalConfirm = true)
    }

    fun triggerAutomationEmergencyStop() {
        GhostAccessibilityService.triggerEmergencyStop()
        emitToast("Automation STOPPED immediately.")
    }

    fun clearAutomationDebugLog() {
        GhostAccessibilityService.clearDebugLog()
        emitToast("Automation debug log cleared.")
    }

    fun clearAutomationLogs() {
        viewModelScope.launch {
            repo.clearAutomationLogs()
            emitToast("Automation receipt log cleared.")
        }
    }

    // --- v3.0 App Automation: choices, media controls, Teach-a-Flow recipes, floating orb ---

    fun tapDetectedAutomationChoice(index: Int) {
        emitToast(GhostAccessibilityService.tapDetectedChoice(index))
    }

    fun controlMediaAction(action: String) {
        emitToast(GhostAccessibilityService.controlMedia(action))
    }

    fun toggleFloatingOrb(enabled: Boolean) {
        val ok = GhostAccessibilityService.setFloatingOrbEnabled(enabled)
        emitToast(
            when {
                enabled && ok -> "Floating Jarvis Orb ON (tap orb to return)."
                enabled && !ok -> "Enable Accessibility & Overlay permissions first."
                else -> "Floating Jarvis Orb OFF."
            }
        )
    }

    fun startRecipeRecording() {
        GhostAccessibilityService.startRecipeRecording()
        emitToast("Recording steps... switch to target app and perform actions. Passwords excluded.")
    }

    fun stopAndSaveRecipe(name: String) {
        val steps = GhostAccessibilityService.stopRecipeRecording()
        if (steps.isEmpty()) {
            emitToast("No steps recorded — recipe not saved.")
            return
        }
        val pkg = steps.firstOrNull()?.split("|")?.getOrNull(1).orEmpty()
        viewModelScope.launch {
            repo.saveAutomationRecipe(name, pkg, steps)
            emitToast("Saved recipe '$name' (${steps.size} steps).")
        }
    }

    fun runAutomationRecipe(recipe: AutomationRecipeEntity) {
        viewModelScope.launch {
            val res = repo.runAutomationRecipe(recipe)
            emitToast("Recipe '${recipe.name}': ${res.status}")
        }
    }

    fun deleteAutomationRecipe(id: Long) {
        viewModelScope.launch {
            repo.deleteAutomationRecipe(id)
            emitToast("Recipe deleted.")
        }
    }

    private fun emitToast(msg: String) {
        _toast.tryEmit(msg)
    }

    class Factory(private val repo: GhostRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GhostViewModel(repo) as T
        }
    }
}
