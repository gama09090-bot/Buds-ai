package com.example.budsai.data.repositories

import com.example.budsai.data.database.BudsAiDatabase
import com.example.budsai.data.database.CommandHistoryEntity
import com.example.budsai.data.database.CustomAliasEntity
import com.example.budsai.data.database.FavoriteAppEntity
import com.example.budsai.data.database.NotificationRecordEntity
import com.example.budsai.data.database.PdfDocumentEntity
import com.example.budsai.data.preferences.AppThemeMode
import com.example.budsai.data.preferences.BudsAiPreferences
import com.example.budsai.data.preferences.MicrophoneSourcePreference
import com.example.budsai.data.preferences.PreferredVideoPlayer
import com.example.budsai.core.audio.MicAudioSourceOption
import com.example.budsai.core.audio.SoftVoicePreset
import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.data.preferences.VoiceLanguageMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class BudsAiRepository(
    private val database: BudsAiDatabase,
    private val preferences: BudsAiPreferences
) {
    val settings: Flow<UserSettings> = preferences.settingsFlow
    val recentCommands: Flow<List<CommandHistoryEntity>> = database.commandHistoryDao().observeRecentCommands()
    val pdfDocumentsByName: Flow<List<PdfDocumentEntity>> = database.pdfDocumentDao().observeAllByName()
    val pdfDocumentsByDate: Flow<List<PdfDocumentEntity>> = database.pdfDocumentDao().observeAllByDate()
    val recentPdfDocuments: Flow<List<PdfDocumentEntity>> = database.pdfDocumentDao().observeRecent()
    val customAliases: Flow<List<CustomAliasEntity>> = database.customAliasDao().observeAll()
    val notifications: Flow<List<NotificationRecordEntity>> = database.notificationRecordDao().observeRecent()
    val favoriteApps: Flow<List<FavoriteAppEntity>> = database.favoriteAppDao().observeFavorites()
    val recentApps: Flow<List<FavoriteAppEntity>> = database.favoriteAppDao().observeRecent()

    suspend fun currentSettings(): UserSettings = preferences.settingsFlow.first()

    suspend fun recordCommand(
        rawTranscript: String,
        category: String,
        response: String,
        languageTag: String,
        confidence: Float,
        succeeded: Boolean
    ) {
        val current = currentSettings()
        if (current.features.privacyMode || !current.wakeWord.saveVoiceHistory) return
        database.commandHistoryDao().insert(
            CommandHistoryEntity(
                rawTranscript = rawTranscript,
                commandCategory = category,
                assistantResponse = response,
                languageTag = languageTag,
                confidence = confidence,
                succeeded = succeeded
            )
        )
        database.commandHistoryDao().pruneOld()
    }

    suspend fun clearCommandHistory() = database.commandHistoryDao().clearAll()

    suspend fun savePdfDocuments(docs: List<PdfDocumentEntity>) {
        database.pdfDocumentDao().upsertAll(docs)
    }

    suspend fun savePdfDocument(doc: PdfDocumentEntity) {
        database.pdfDocumentDao().upsert(doc)
    }

    suspend fun getPdfSnapshot(): List<PdfDocumentEntity> = database.pdfDocumentDao().getAllSnapshot()

    suspend fun updatePdfProgress(uri: String, page: Int, pageCount: Int, isScanned: Boolean) {
        database.pdfDocumentDao().updateReadingProgress(
            uri = uri,
            page = page,
            pageCount = pageCount,
            isScanned = isScanned,
            openedAt = System.currentTimeMillis()
        )
    }

    suspend fun removePdfDocument(uri: String) = database.pdfDocumentDao().deleteByUri(uri)

    suspend fun clearPdfIndex() = database.pdfDocumentDao().clearAll()

    suspend fun addCustomAlias(spokenAlias: String, targetCommand: String) {
        val cleanAlias = spokenAlias.trim()
        val cleanTarget = targetCommand.trim()
        if (cleanAlias.isEmpty() || cleanTarget.isEmpty()) return
        database.customAliasDao().insert(
            CustomAliasEntity(
                spokenAlias = cleanAlias,
                normalizedAlias = cleanAlias.lowercase(),
                targetCommand = cleanTarget
            )
        )
    }

    suspend fun deleteCustomAlias(id: Long) = database.customAliasDao().deleteById(id)

    suspend fun getAliasesSnapshot(): List<CustomAliasEntity> = database.customAliasDao().getAllSnapshot()

    suspend fun recordNotification(record: NotificationRecordEntity) {
        if (currentSettings().features.privacyMode) return
        database.notificationRecordDao().insert(record)
        database.notificationRecordDao().pruneOld()
    }

    suspend fun getRecentNotificationsSnapshot(): List<NotificationRecordEntity> =
        database.notificationRecordDao().getRecentSnapshot()

    suspend fun markNotificationRead(id: Long) = database.notificationRecordDao().markRead(id)

    suspend fun clearNotifications() = database.notificationRecordDao().clearAll()

    suspend fun recordAppLaunch(packageName: String, label: String) {
        val existing = database.favoriteAppDao().findByPackage(packageName)
        database.favoriteAppDao().upsert(
            FavoriteAppEntity(
                packageName = packageName,
                appLabel = label,
                isFavorite = existing?.isFavorite ?: false,
                launchCount = (existing?.launchCount ?: 0) + 1,
                lastLaunchedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun toggleFavoriteApp(packageName: String, label: String) {
        val existing = database.favoriteAppDao().findByPackage(packageName)
        database.favoriteAppDao().upsert(
            FavoriteAppEntity(
                packageName = packageName,
                appLabel = label,
                isFavorite = !(existing?.isFavorite ?: false),
                launchCount = existing?.launchCount ?: 0,
                lastLaunchedAt = existing?.lastLaunchedAt ?: System.currentTimeMillis()
            )
        )
    }

    suspend fun clearAllLocalUserData() {
        database.commandHistoryDao().clearAll()
        database.notificationRecordDao().clearAll()
        database.customAliasDao().clearAll()
        database.favoriteAppDao().clearAll()
    }

    suspend fun setThemeMode(mode: AppThemeMode) = preferences.setThemeMode(mode)
    suspend fun setVoiceLanguage(mode: VoiceLanguageMode) = preferences.setVoiceLanguage(mode)
    suspend fun setTtsVoiceName(name: String) = preferences.setTtsVoiceName(name)
    suspend fun setSpeechSpeed(speed: Float) = preferences.setSpeechSpeed(speed)
    suspend fun setAssistantVolume(volume: Float) = preferences.setAssistantVolume(volume)
    suspend fun setRequireConfirmation(enabled: Boolean) = preferences.setRequireConfirmation(enabled)
    suspend fun setPreferBluetoothMic(enabled: Boolean) = preferences.setPreferBluetoothMic(enabled)
    suspend fun setAutoReadNotifications(enabled: Boolean) = preferences.setAutoReadNotifications(enabled)
    suspend fun setLowPowerMinimalMotion(enabled: Boolean) = preferences.setLowPowerMinimalMotion(enabled)
    suspend fun setOnboardingSeen(seen: Boolean) = preferences.setOnboardingSeen(seen)
    suspend fun setSelectedPdfFolderUri(uri: String) = preferences.setSelectedPdfFolderUri(uri)
    suspend fun toggleAllowedNotificationPackage(pkg: String) = preferences.toggleAllowedNotificationPackage(pkg)
    suspend fun updateFeatureToggle(key: String, enabled: Boolean) = preferences.updateFeatureToggle(key, enabled)
    suspend fun setWakeWordEnabled(enabled: Boolean) = preferences.setWakeWordEnabled(enabled)
    suspend fun setWakePhrase(phrase: String) = preferences.setWakePhrase(phrase)
    suspend fun setAllowBareGamma(enabled: Boolean) = preferences.setAllowBareGamma(enabled)
    suspend fun setWakeWordSensitivity(sensitivity: Float) = preferences.setWakeWordSensitivity(sensitivity)
    suspend fun setVadSampleRateHz(sampleRateHz: Int) = preferences.setVadSampleRateHz(sampleRateHz)
    suspend fun setWakeVoiceConfirmation(enabled: Boolean) = preferences.setWakeVoiceConfirmation(enabled)
    suspend fun setWakeSoundChime(enabled: Boolean) = preferences.setWakeSoundChime(enabled)
    suspend fun setWakeVibrationEnabled(enabled: Boolean) = preferences.setWakeVibrationEnabled(enabled)
    suspend fun setWakeListeningIndicator(enabled: Boolean) = preferences.setWakeListeningIndicator(enabled)
    suspend fun setWakeBatterySaving(enabled: Boolean) = preferences.setWakeBatterySaving(enabled)
    suspend fun setMicSourcePreference(source: MicrophoneSourcePreference) = preferences.setMicSourcePreference(source)
    suspend fun setAutoEnableOnBluetoothConnect(enabled: Boolean) = preferences.setAutoEnableOnBluetoothConnect(enabled)
    suspend fun setAllowNetworkSpeechFallback(enabled: Boolean) = preferences.setAllowNetworkSpeechFallback(enabled)
    suspend fun setSaveVoiceHistory(enabled: Boolean) = preferences.setSaveVoiceHistory(enabled)
    suspend fun setAutoStartOnBootEnabled(enabled: Boolean) = preferences.setAutoStartOnBootEnabled(enabled)
    suspend fun setShizukuAppCloseEnabled(enabled: Boolean) = preferences.setShizukuAppCloseEnabled(enabled)
    suspend fun setShizukuDirectCallEnabled(enabled: Boolean) = preferences.setShizukuDirectCallEnabled(enabled)
    suspend fun setAlwaysAskBeforeOpening(enabled: Boolean) = preferences.setAlwaysAskBeforeOpening(enabled)
    suspend fun setPreferredVideoPlayer(player: PreferredVideoPlayer) = preferences.setPreferredVideoPlayer(player)
    suspend fun setOpenPdfInBuiltInReader(enabled: Boolean) = preferences.setOpenPdfInBuiltInReader(enabled)
    suspend fun setKeepNewPipeAlive(enabled: Boolean) = preferences.setKeepNewPipeAlive(enabled)
    suspend fun setShizukuFullPdfStorage(enabled: Boolean) = preferences.setShizukuFullPdfStorage(enabled)
    suspend fun setShizukuAutoAllowNotificationListener(enabled: Boolean) =
        preferences.setShizukuAutoAllowNotificationListener(enabled)
    suspend fun setWakeScreenForOfficialYouTube(enabled: Boolean) =
        preferences.setWakeScreenForOfficialYouTube(enabled)
    suspend fun addStudyFolderUri(uri: String) = preferences.addStudyFolderUri(uri)
    suspend fun removeStudyFolderUri(uri: String) = preferences.removeStudyFolderUri(uri)
    suspend fun setSoftVoiceBoostEnabled(enabled: Boolean) = preferences.setSoftVoiceBoostEnabled(enabled)
    suspend fun setSoftVoiceGain(gain: Float) = preferences.setSoftVoiceGain(gain)
    suspend fun setSoftVoicePreset(preset: SoftVoicePreset) = preferences.setSoftVoicePreset(preset)
    suspend fun setMicAudioSource(option: MicAudioSourceOption) = preferences.setMicAudioSource(option)
    suspend fun setQuickExecuteSafeControls(enabled: Boolean) = preferences.setQuickExecuteSafeControls(enabled)
}
