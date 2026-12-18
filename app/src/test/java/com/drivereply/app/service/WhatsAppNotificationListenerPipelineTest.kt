package com.drivereply.app.service

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.drivereply.app.data.AppDatabase
import com.drivereply.app.data.MessageTemplate
import com.drivereply.app.data.PreferencesManager
import com.drivereply.app.data.ReplyLogEntry
import com.drivereply.app.data.TemplateRule
import com.drivereply.app.service.DriveReplyService.DrivingStateSource
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WhatsAppNotificationListenerPipelineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var listener: WhatsAppNotificationListener
    private val sentReplies = mutableListOf<SentReply>()
    private var currentNowMs: Long = 1_700_000_000_000L
    private var currentLocalDateTime: LocalDateTime = LocalDateTime.of(2026, 12, 17, 14, 0)

    private data class SentReply(
        val resultKey: String,
        val body: String,
        val source: Int
    )

    @Before
    fun setUp() {
        DriveReplyService.resetStateForTest()
        sentReplies.clear()
        currentNowMs = 1_700_000_000_000L
        currentLocalDateTime = LocalDateTime.of(2026, 12, 17, 14, 0)

        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { tempFolder.newFile("listener_pipeline.preferences_pb") }
        )
        preferencesManager = PreferencesManager(dataStore)

        listener = WhatsAppNotificationListener().apply {
            ioDispatcher = UnconfinedTestDispatcher()
            preferencesManagerOverride = preferencesManager
            databaseOverride = database
            nowMsProvider = { currentNowMs }
            nowProvider = { currentLocalDateTime }
            replySender = { action, fillInIntent ->
                val resultKey = action.remoteInputs!!.first().resultKey
                val text = RemoteInput.getResultsFromIntent(fillInIntent)
                    ?.getCharSequence(resultKey)
                    ?.toString()
                    .orEmpty()
                val source = RemoteInput.getResultsSource(fillInIntent)
                sentReplies.add(SentReply(resultKey = resultKey, body = text, source = source))
            }
        }
    }

    @After
    fun tearDown() {
        listener.onDestroy()
        DriveReplyService.resetStateForTest()
        database.close()
        dataStoreScope.cancel()
    }

    @Test
    fun all9SupportedApps_sendRemoteInputReplyAndLogToDatabase() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving right now", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        for ((index, app) in SupportedMessagingPackages.supportedApps.withIndex()) {
            val contact = "Contact-$index"
            val sbn = buildMessagingSbn(
                packageName = app.packageName,
                tag = "thread-$index",
                id = 100 + index,
                senderName = contact,
                text = "Hello from ${app.label}",
                messageTimestampMs = currentNowMs
            )
            listener.handleNotificationPosted(sbn)?.join()
        }

        assertEquals(SupportedMessagingPackages.supportedApps.size, sentReplies.size)
        sentReplies.forEach { reply ->
            assertEquals("Driving right now", reply.body)
            assertEquals(RemoteInput.SOURCE_FREE_FORM_INPUT, reply.source)
        }

        val logs = database.replyLogDao().getAll().first()
        assertEquals(SupportedMessagingPackages.supportedApps.size, logs.size)
        assertEquals(
            SupportedMessagingPackages.supportedApps.map { it.packageName }.toSet(),
            logs.map { it.packageName }.toSet()
        )
    }

    @Test
    fun unsupportedPackage_groupSummary_andMissingExtras_areSkippedSynchronously() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        val unsupported = buildMessagingSbn(
            packageName = "com.instagram.android",
            tag = "ig-1",
            id = 1,
            senderName = "Alice",
            text = "Hi",
            messageTimestampMs = currentNowMs
        )
        assertNull(listener.handleNotificationPosted(unsupported))

        val summaryNotif = buildMessagingNotification(
            senderName = "Alice",
            text = "2 messages",
            messageTimestampMs = currentNowMs,
            isGroupSummary = true
        )
        assertNull(
            listener.handleNotificationPosted(
                buildSbn("com.whatsapp", "summary", 2, summaryNotif, currentNowMs)
            )
        )

        val noExtrasNotif = Notification().apply {
            extras = null
        }
        assertNull(
            listener.handleNotificationPosted(
                buildSbn("com.whatsapp", "empty", 3, noExtrasNotif, currentNowMs)
            )
        )

        assertTrue(sentReplies.isEmpty())
        assertTrue(database.replyLogDao().getAll().first().isEmpty())
    }

    @Test
    fun preDrivingBaseline_skipsUnchangedRepost_allowsNewMessage_andClearsOnRemove() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )

        val oldMessageTs = 100_000L
        val baselineSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "chat-bob",
            id = 10,
            senderName = "Bob",
            text = "Earlier unread",
            messageTimestampMs = oldMessageTs,
            postTime = oldMessageTs + 10L
        )
        // Driving OFF: records pre-driving snapshot
        assertNull(listener.handleNotificationPosted(baselineSbn))

        // Driving starts at 200_000L
        currentNowMs = 200_000L
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs)

        // Reposted identical notification while driving (postTime advances, message timestamp unchanged) -> skipped synchronously
        val repostedSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "chat-bob",
            id = 10,
            senderName = "Bob",
            text = "Earlier unread",
            messageTimestampMs = oldMessageTs,
            postTime = currentNowMs + 5_000L
        )
        assertNull(listener.handleNotificationPosted(repostedSbn))

        // Unseen notification whose timestamp predates drivingStartedAtMs - CLOCK_SKEW_TOLERANCE_MS -> skipped
        val predatingSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "chat-cara",
            id = 11,
            senderName = "Cara",
            text = "Old unread",
            messageTimestampMs = currentNowMs - WhatsAppNotificationListener.CLOCK_SKEW_TOLERANCE_MS - 1_000L,
            postTime = currentNowMs
        )
        assertNull(listener.handleNotificationPosted(predatingSbn))

        // Genuinely new message in Bob's chat -> replies
        currentNowMs = 205_000L
        val newSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "chat-bob",
            id = 10,
            senderName = "Bob",
            text = "New question",
            messageTimestampMs = currentNowMs,
            postTime = currentNowMs
        )
        listener.handleNotificationPosted(newSbn)?.join()
        assertEquals(1, sentReplies.size)

        // Driving OFF -> onNotificationRemoved clears baseline so a fresh message later sends cleanly
        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH, nowMs = 210_000L)
        listener.onNotificationRemoved(newSbn)
        assertEquals(1, sentReplies.size)
    }

    @Test
    fun monitoringServiceDisabled_skipsReply() = runTest {
        preferencesManager.setServiceEnabled(false)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        val sbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "chat-1",
            id = 20,
            senderName = "Alice",
            text = "Hi",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(sbn)?.join()

        assertTrue(sentReplies.isEmpty())
        assertTrue(database.replyLogDao().getAll().first().isEmpty())
    }

    @Test
    fun selfMessage_isSkippedAndDoesNotBlockSubsequentIncomingReply() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Auto reply", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        val selfEcho = buildMessagingSbn(
            packageName = "org.telegram.messenger",
            tag = "tg-alice",
            id = 30,
            senderName = "Driver",
            senderKey = "self:1",
            conversationTitle = "Alice",
            text = "Sent from desktop",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(selfEcho)?.join()
        assertTrue(sentReplies.isEmpty())

        val incoming = buildMessagingSbn(
            packageName = "org.telegram.messenger",
            tag = "tg-alice",
            id = 30,
            senderName = "Alice",
            senderKey = "tg:alice",
            conversationTitle = "Alice",
            text = "Got it",
            messageTimestampMs = currentNowMs + 1_000L
        )
        listener.handleNotificationPosted(incoming)?.join()
        assertEquals(1, sentReplies.size)
        assertEquals(1, database.replyLogDao().getAll().first().size)
    }

    @Test
    fun groupChat_respectsPreferenceAndDedupesAcrossUnreadSuffixChanges() = runTest {
        preferencesManager.setServiceEnabled(true)
        preferencesManager.setReplyInGroupChats(false)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "In traffic", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        val groupMsg1 = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = null,
            id = 40,
            senderName = "Mom",
            conversationTitle = "Family (1 new message)",
            isGroup = true,
            text = "Dinner?",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(groupMsg1)?.join()
        assertTrue(sentReplies.isEmpty())

        preferencesManager.setReplyInGroupChats(true)
        listener.handleNotificationPosted(groupMsg1)?.join()
        assertEquals(1, sentReplies.size)

        // Second message in same group updates unread suffix without a tag -> deduped cleanly
        val groupMsg2 = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = null,
            id = 40,
            senderName = "Dad",
            conversationTitle = "Family (2 new messages)",
            isGroup = true,
            text = "At 7pm",
            messageTimestampMs = currentNowMs + 1_000L
        )
        listener.handleNotificationPosted(groupMsg2)?.join()
        assertEquals(1, sentReplies.size)
        assertEquals("Family", database.replyLogDao().getAll().first().single().contactName)
    }

    @Test
    fun persistedDatabaseCooldown_suppressesAcrossSessionReset_exceptManualSimulation() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        val first = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = null,
            id = 50,
            senderName = "Alice",
            text = "Ping 1",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(first)?.join()
        assertEquals(1, sentReplies.size)

        // Simulate process/session reset while persisted reply_log remains within 15m cooldown
        DriveReplyService.resetStateForTest()
        currentNowMs += 60_000L
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 5_000L)

        val second = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = null,
            id = 50,
            senderName = "Alice",
            text = "Ping 2",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(second)?.join()
        assertEquals(1, sentReplies.size)

        // Manual simulation bypasses persisted cooldown for developer testing
        DriveReplyService.setDrivingState(true, DrivingStateSource.MANUAL_SIMULATION, nowMs = currentNowMs)
        val third = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = null,
            id = 50,
            senderName = "Alice",
            text = "Ping 3",
            messageTimestampMs = currentNowMs + 1_000L
        )
        listener.handleNotificationPosted(third)?.join()
        assertEquals(2, sentReplies.size)
    }

    @Test
    fun templateResolution_prioritizesContactRuleOverScheduleRuleOverDefaultAndSkipsWhenNoneActive() = runTest {
        preferencesManager.setServiceEnabled(true)
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        // Verify clean skip when no active template and no matching rules exist
        val noTemplateSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-none",
            id = 60,
            senderName = "Stranger",
            text = "Hello",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(noTemplateSbn)?.join()
        assertTrue(sentReplies.isEmpty())

        val defaultTpl = MessageTemplate(id = "tpl-default", name = "Default", body = "Default reply", isActive = true)
        val nightTpl = MessageTemplate(id = "tpl-night", name = "Night", body = "Night reply", isActive = false)
        val vipTpl = MessageTemplate(id = "tpl-vip", name = "VIP", body = "VIP reply", isActive = false)
        database.messageTemplateDao().insert(defaultTpl)
        database.messageTemplateDao().insert(nightTpl)
        database.messageTemplateDao().insert(vipTpl)

        // Overnight rule: Monday-Friday 22:00 - 06:00
        database.templateRuleDao().insert(
            TemplateRule(
                id = "rule-night",
                templateId = nightTpl.id,
                contactName = null,
                daysOfWeek = "1,2,3,4,5",
                startTime = 22 * 3_600_000L,
                endTime = 6 * 3_600_000L
            )
        )
        // Contact rule for Alice (also valid during the overnight window)
        database.templateRuleDao().insert(
            TemplateRule(
                id = "rule-vip",
                templateId = vipTpl.id,
                contactName = "alice",
                daysOfWeek = null,
                startTime = null,
                endTime = null
            )
        )

        // Tuesday 02:00 (effective overnight day = Monday = 1)
        currentLocalDateTime = LocalDateTime.of(2026, 12, 15, 2, 0)

        // Contact rule wins over schedule rule (even when legacy title has unread suffix)
        val vipSbn = buildSbn(
            packageName = "com.samsung.android.messaging",
            tag = null,
            id = 61,
            notification = buildLegacyTextNotification(title = "Alice (2 new messages)", text = "Up?"),
            postTime = currentNowMs
        )
        listener.handleNotificationPosted(vipSbn)?.join()
        assertEquals("VIP reply", sentReplies.last().body)

        // Other contact matches overnight schedule rule
        val nightSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-bob",
            id = 62,
            senderName = "Bob",
            text = "Hey",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(nightSbn)?.join()
        assertEquals("Night reply", sentReplies.last().body)

        // Tuesday 14:00 -> outside overnight schedule -> falls back to active default
        currentLocalDateTime = LocalDateTime.of(2026, 12, 15, 14, 0)
        val daySbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-cara",
            id = 63,
            senderName = "Cara",
            text = "Hey",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(daySbn)?.join()
        assertEquals("Default reply", sentReplies.last().body)
    }

    @Test
    fun missingReplyAction_andDrivingEndedBeforeSend_skipSafely() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        val noReplyAction = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(Person.Builder().setName("Me").build())
                    .addMessage("Voice call missed", currentNowMs, Person.Builder().setName("Alice").build())
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, android.R.drawable.ic_menu_call),
                    "Call back",
                    PendingIntent.getBroadcast(context, 70, Intent("com.test.CALL"), PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
            .build()
        listener.handleNotificationPosted(buildSbn("com.whatsapp", "t-noreply", 70, noReplyAction, currentNowMs))?.join()
        assertTrue(sentReplies.isEmpty())

        // Driving stops inside the async check before send
        listener.ioDispatcher = Dispatchers.Default
        val validSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-ended",
            id = 71,
            senderName = "Bob",
            text = "Hi",
            messageTimestampMs = currentNowMs
        )
        DriveReplyService.setDrivingState(false, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs + 100L)
        assertNull(listener.handleNotificationPosted(validSbn))
        assertTrue(sentReplies.isEmpty())
    }

    @Test
    fun sendFailure_rollsBackDedupeSoRetrySucceeds_andWritesNoReplyLog() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)

        var shouldFail = true
        listener.replySender = { action, fillInIntent ->
            if (shouldFail) {
                throw PendingIntent.CanceledException("Simulated canceled PendingIntent")
            }
            val resultKey = action.remoteInputs!!.first().resultKey
            val text = RemoteInput.getResultsFromIntent(fillInIntent)
                ?.getCharSequence(resultKey)
                ?.toString()
                .orEmpty()
            sentReplies.add(SentReply(resultKey, text, RemoteInput.getResultsSource(fillInIntent)))
        }

        val sbn1 = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-retry",
            id = 80,
            senderName = "Alice",
            text = "First attempt",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(sbn1)?.join()
        assertTrue(sentReplies.isEmpty())
        assertTrue(database.replyLogDao().getAll().first().isEmpty())

        shouldFail = false
        val sbn2 = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-retry",
            id = 80,
            senderName = "Alice",
            text = "Second attempt",
            messageTimestampMs = currentNowMs + 1_000L
        )
        listener.handleNotificationPosted(sbn2)?.join()
        assertEquals(1, sentReplies.size)
        assertEquals(1, database.replyLogDao().getAll().first().size)
    }

    @Test
    fun logRetentionDays_prunesExpiredEntriesAfterSending() = runTest {
        preferencesManager.setServiceEnabled(true)
        preferencesManager.setLogRetentionDays(30)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving", isActive = true)
        )

        val dayMs = 24 * 60 * 60 * 1000L
        database.replyLogDao().insert(
            ReplyLogEntry(
                id = "old-entry",
                contactName = "Old Contact",
                templateName = "Driving",
                messageSent = "Old",
                packageName = "com.whatsapp",
                timestamp = currentNowMs - (40 * dayMs)
            )
        )
        database.replyLogDao().insert(
            ReplyLogEntry(
                id = "recent-entry",
                contactName = "Recent Contact",
                templateName = "Driving",
                messageSent = "Recent",
                packageName = "com.whatsapp",
                timestamp = currentNowMs - (2 * dayMs)
            )
        )

        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 1_000L)
        val sbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "t-fresh",
            id = 90,
            senderName = "Fresh Contact",
            text = "Hi",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(sbn)?.join()

        val remainingIds = database.replyLogDao().getAll().first().map { it.contactName }.toSet()
        assertEquals(setOf("Recent Contact", "Fresh Contact"), remainingIds)
    }

    @Test
    fun onReplySentHook_isInvokedOnlyWhenRemoteInputSendSucceeds() = runTest {
        preferencesManager.setServiceEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(id = "tpl-default", name = "Driving", body = "Driving right now", isActive = true)
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.ANDROID_AUTO, nowMs = currentNowMs - 1_000L)

        val hookEvents = mutableListOf<Pair<String, String>>()
        listener.onReplySentHook = { contact, pkg ->
            hookEvents.add(contact to pkg)
        }

        val okSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "hook-ok",
            id = 501,
            senderName = "Alice",
            text = "On my way",
            messageTimestampMs = currentNowMs
        )
        listener.handleNotificationPosted(okSbn)?.join()
        assertEquals(listOf("Alice" to "com.whatsapp"), hookEvents)

        // Failing send must not trigger companion reply cue hook
        listener.replySender = { _, _ -> throw RuntimeException("Simulated send failure") }
        val failSbn = buildMessagingSbn(
            packageName = "com.whatsapp",
            tag = "hook-fail",
            id = 502,
            senderName = "Bob",
            text = "Hello?",
            messageTimestampMs = currentNowMs + 1_000L
        )
        listener.handleNotificationPosted(failSbn)?.join()
        assertEquals(1, hookEvents.size)
    }

    @Test
    fun contextPersonalization_resolvesVariablesAndAppendsIntentOnlyForDirectChats() = runTest {
        preferencesManager.setServiceEnabled(true)
        preferencesManager.setReplyInGroupChats(true)
        preferencesManager.setContextPersonalizationEnabled(true)
        database.messageTemplateDao().insert(
            MessageTemplate(
                id = "tpl-vars",
                name = "Smart",
                body = "Hi {first_name}, driving right now (via {app}).",
                isActive = true,
            )
        )
        DriveReplyService.setDrivingState(true, DrivingStateSource.BLUETOOTH, nowMs = currentNowMs - 10 * 60_000L)

        com.drivereply.app.util.DebugEventLogger.setEnabled(true)
        try {
            val directUrgent = buildMessagingSbn(
                packageName = "com.whatsapp",
                tag = "ctx-direct",
                id = 601,
                senderName = "Alice Johnson",
                text = "SECRET_INCOMING_BODY Urgent please call me asap!",
                messageTimestampMs = currentNowMs,
            )
            listener.handleNotificationPosted(directUrgent)?.join()

            val groupUrgent = buildMessagingSbn(
                packageName = "com.whatsapp",
                tag = "ctx-group",
                id = 602,
                senderName = "Bob",
                text = "Urgent! Where are you?",
                messageTimestampMs = currentNowMs + 1_000L,
                conversationTitle = "Roadtrip Crew",
                isGroup = true,
            )
            listener.handleNotificationPosted(groupUrgent)?.join()

            assertEquals(2, sentReplies.size)
            assertEquals(
                "Hi Alice, driving right now (via WhatsApp). If it's urgent, please call me.",
                sentReplies[0].body,
            )
            assertEquals(
                "Hi, driving right now (via WhatsApp).",
                sentReplies[1].body,
            )

            val loggedMessages = database.replyLogDao().getAll().first().map { it.messageSent }.toSet()
            assertTrue(sentReplies[0].body in loggedMessages)
            assertTrue(sentReplies[1].body in loggedMessages)

            // Incoming message text must never appear in DebugEventLogger
            val allLogLines = com.drivereply.app.util.DebugEventLogger.entries.value.joinToString("\n")
            assertTrue("Reply personalized intent=URGENT suffixApplied=true variablesResolved=true" in allLogLines)
            assertTrue("SECRET_INCOMING_BODY" !in allLogLines)
        } finally {
            com.drivereply.app.util.DebugEventLogger.setEnabled(false)
        }
    }

    private fun buildMessagingSbn(
        packageName: String,
        tag: String?,
        id: Int,
        senderName: String,
        text: String,
        messageTimestampMs: Long,
        postTime: Long = messageTimestampMs,
        senderKey: String = "key:$senderName",
        conversationTitle: String? = null,
        isGroup: Boolean = false
    ): StatusBarNotification {
        val notification = buildMessagingNotification(
            senderName = senderName,
            text = text,
            messageTimestampMs = messageTimestampMs,
            senderKey = senderKey,
            conversationTitle = conversationTitle,
            isGroup = isGroup
        )
        return buildSbn(packageName, tag, id, notification, postTime)
    }

    private fun buildMessagingNotification(
        senderName: String,
        text: String,
        messageTimestampMs: Long,
        senderKey: String = "key:$senderName",
        conversationTitle: String? = null,
        isGroup: Boolean = false,
        isGroupSummary: Boolean = false
    ): Notification {
        val self = Person.Builder().setName("Driver").setKey("self:1").build()
        val sender = Person.Builder().setName(senderName).setKey(senderKey).build()
        val style = Notification.MessagingStyle(self)
            .setGroupConversation(isGroup)
            .addMessage(text, messageTimestampMs, sender)
        if (conversationTitle != null) {
            style.setConversationTitle(conversationTitle)
        }
        val replyAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            "Reply",
            PendingIntent.getBroadcast(context, 1, Intent("com.test.REPLY"), PendingIntent.FLAG_MUTABLE)
        )
            .addRemoteInput(RemoteInput.Builder("reply_key").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .build()

        return Notification.Builder(context, "test")
            .setContentTitle(conversationTitle ?: senderName)
            .setStyle(style)
            .setWhen(messageTimestampMs)
            .setGroupSummary(isGroupSummary)
            .addAction(replyAction)
            .build()
    }

    private fun buildLegacyTextNotification(title: String, text: String): Notification {
        val replyAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            "Reply",
            PendingIntent.getBroadcast(context, 2, Intent("com.test.REPLY_SMS"), PendingIntent.FLAG_MUTABLE)
        )
            .addRemoteInput(RemoteInput.Builder("sms_key").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .build()

        return Notification.Builder(context, "test")
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(currentNowMs)
            .addAction(replyAction)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun buildSbn(
        packageName: String,
        tag: String?,
        id: Int,
        notification: Notification,
        postTime: Long
    ): StatusBarNotification {
        return StatusBarNotification(
            packageName,
            packageName,
            id,
            tag,
            1000,
            1000,
            0,
            notification,
            Process.myUserHandle(),
            postTime
        )
    }
}
