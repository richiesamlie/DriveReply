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
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NotificationPayloadRobolectricTest {

    private lateinit var context: Context
    private lateinit var listener: WhatsAppNotificationListener

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        listener = WhatsAppNotificationListener()
    }

    @Test
    fun whatsappOneToOneWithPlatformGroupFlagQuirk_isNotTreatedAsGroup() {
        val self = Person.Builder().setName("Me").build()
        val alice = Person.Builder().setName("Alice").setKey("whatsapp:alice").build()
        val style = Notification.MessagingStyle(self)
            .setConversationTitle("Alice")
            .setGroupConversation(true)
            .addMessage("On my way!", 1_700_000_000_000L, alice)

        val notification = Notification.Builder(context, "test")
            .setContentTitle("Alice")
            .setStyle(style)
            .build()

        assertFalse(
            listener.isLikelyGroupConversation("com.whatsapp", notification, notification.extras)
        )
        assertEquals(
            "Alice",
            listener.extractContactName("com.whatsapp", notification, notification.extras)
        )
    }

    @Test
    fun whatsappGroupChat_isDetectedAsGroupAndStripsUnreadSuffix() {
        val self = Person.Builder().setName("Me").build()
        val mom = Person.Builder().setName("Mom").setKey("whatsapp:mom").build()
        val style = Notification.MessagingStyle(self)
            .setConversationTitle("Family (3 new messages)")
            .setGroupConversation(true)
            .addMessage("Dinner is at 7", 1_700_000_000_000L, mom)

        val notification = Notification.Builder(context, "test")
            .setContentTitle("Family (3 new messages)")
            .setStyle(style)
            .build()

        assertTrue(
            listener.isLikelyGroupConversation("com.whatsapp", notification, notification.extras)
        )
        assertEquals(
            "Family",
            listener.extractContactName("com.whatsapp", notification, notification.extras)
        )
    }

    @Test
    fun telegramAndSignal_selfMessageDetectionHandlesNameKeyUriAndNullSender() {
        val self = Person.Builder()
            .setName("Driver User")
            .setKey("tg:self-1")
            .setUri("tel:+15550001")
            .build()

        val byKey = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(self).addMessage(
                    "Sent from desktop",
                    1_700_000_001_000L,
                    Person.Builder().setName("Other Display").setKey("tg:self-1").build()
                )
            )
            .build()
        assertTrue(listener.isSelfMessage(byKey, byKey.extras, "Other Display"))

        val byUri = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(self).addMessage(
                    "Echo",
                    1_700_000_002_000L,
                    Person.Builder().setName("Alias").setUri("tel:+15550001").build()
                )
            )
            .build()
        assertTrue(listener.isSelfMessage(byUri, byUri.extras, "Alias"))

        val nullSender = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(self).addMessage(
                    "Outgoing system sync",
                    1_700_000_003_000L,
                    null as Person?
                )
            )
            .build()
        assertTrue(listener.isSelfMessage(nullSender, nullSender.extras, "Bob"))

        val genuineIncoming = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(self).addMessage(
                    "Hey, call when free",
                    1_700_000_004_000L,
                    Person.Builder().setName("Bob").setKey("signal:bob").build()
                )
            )
            .build()
        assertFalse(listener.isSelfMessage(genuineIncoming, genuineIncoming.extras, "Bob"))
    }

    @Test
    fun findReplyAction_prefersSemanticReplyActionOverNonReplyAndWearableActions() {
        val replyPending = PendingIntent.getBroadcast(
            context, 1, Intent("com.test.REPLY"), PendingIntent.FLAG_MUTABLE
        )
        val markReadPending = PendingIntent.getBroadcast(
            context, 2, Intent("com.test.READ"), PendingIntent.FLAG_IMMUTABLE
        )
        val genericRemoteAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_edit),
            "Quick Note",
            replyPending
        )
            .addRemoteInput(RemoteInput.Builder("note_key").build())
            .build()

        val semanticReplyAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            "Reply",
            replyPending
        )
            .addRemoteInput(RemoteInput.Builder("reply_key").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(true)
            .build()

        val markReadAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_view),
            "Mark as read",
            markReadPending
        ).build()

        val notification = Notification.Builder(context, "test")
            .addAction(markReadAction)
            .addAction(genericRemoteAction)
            .addAction(semanticReplyAction)
            .build()

        val selected = listener.findReplyAction(notification)
        assertNotNull(selected)
        assertEquals("Reply", selected?.title?.toString())
        assertEquals("reply_key", selected?.remoteInputs?.firstOrNull()?.resultKey)
    }

    @Test
    fun extractMessageSnapshot_capturesLatestTimestampAndChangesWithNewMessages() {
        val alice = Person.Builder().setName("Alice").build()
        val self = Person.Builder().setName("Me").build()

        val notif1 = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(self)
                    .addMessage("First", 10_000L, alice)
            )
            .build()
        @Suppress("DEPRECATION")
        val sbn1 = StatusBarNotification(
            "com.google.android.apps.messaging",
            "com.google.android.apps.messaging",
            101,
            "thread-1",
            1000,
            1000,
            0,
            notif1,
            Process.myUserHandle(),
            10_500L
        )
        val snap1 = listener.extractMessageSnapshot(sbn1, notif1.extras)

        val notif2 = Notification.Builder(context, "test")
            .setStyle(
                Notification.MessagingStyle(self)
                    .addMessage("First", 10_000L, alice)
                    .addMessage("Second", 25_000L, alice)
            )
            .build()
        @Suppress("DEPRECATION")
        val sbn2 = StatusBarNotification(
            "com.google.android.apps.messaging",
            "com.google.android.apps.messaging",
            101,
            "thread-1",
            1000,
            1000,
            0,
            notif2,
            Process.myUserHandle(),
            25_100L
        )
        val snap2 = listener.extractMessageSnapshot(sbn2, notif2.extras)

        assertEquals(10_000L, snap1.messageTimestampMs)
        assertEquals(25_000L, snap2.messageTimestampMs)
        assertNotNull(snap1.contentSignature)
        assertNotEquals(snap1.contentSignature, snap2.contentSignature)
    }

    @Test
    fun supportedAppMatrix_coversAll9SupportedPackagesAndExtractsContactsAndReplies() {
        data class AppFixture(
            val packageName: String,
            val contactName: String,
            val expectedGroup: Boolean,
            val buildNotification: () -> Notification,
            val tag: String? = "thread-1",
            val expectedDedupeKey: String
        )

        val self = Person.Builder().setName("Driver").setKey("self:key").build()
        val fixtures = listOf(
            AppFixture(
                packageName = "com.whatsapp",
                contactName = "Alice",
                expectedGroup = false,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("Alice").setKey("wa:alice").build(),
                        conversationTitle = "Alice",
                        isGroup = true, // WhatsApp 1:1 quirk
                        text = "On my way"
                    )
                },
                expectedDedupeKey = "com.whatsapp|tag:thread-1"
            ),
            AppFixture(
                packageName = "com.whatsapp.w4b",
                contactName = "Acme Support",
                expectedGroup = false,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("Acme Support").setKey("w4b:acme").build(),
                        conversationTitle = "Acme Support",
                        isGroup = true, // WhatsApp Business 1:1 quirk
                        text = "Order ready"
                    )
                },
                expectedDedupeKey = "com.whatsapp.w4b|tag:thread-1"
            ),
            AppFixture(
                packageName = "org.telegram.messenger",
                contactName = "Pavel",
                expectedGroup = false,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("Pavel").setKey("tg:pavel").build(),
                        conversationTitle = null,
                        isGroup = false,
                        text = "Ping"
                    )
                },
                expectedDedupeKey = "org.telegram.messenger|tag:thread-1"
            ),
            AppFixture(
                packageName = "org.thunderdog.challegram",
                contactName = "Team Sync",
                expectedGroup = true,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("Elena").setKey("tgx:elena").build(),
                        conversationTitle = "Team Sync (2 new messages)",
                        isGroup = true,
                        text = "Starting in 5m",
                        useWearableReply = true
                    )
                },
                tag = null,
                expectedDedupeKey = "org.thunderdog.challegram|conv:team sync"
            ),
            AppFixture(
                packageName = "org.thoughtcrime.securesms",
                contactName = "Mina",
                expectedGroup = false,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("Mina").setUri("tel:+15550199").build(),
                        conversationTitle = "Mina",
                        isGroup = false,
                        text = "Safe travels"
                    )
                },
                expectedDedupeKey = "org.thoughtcrime.securesms|tag:thread-1"
            ),
            AppFixture(
                packageName = "com.facebook.orca",
                contactName = "Weekend Trip",
                expectedGroup = true,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("Sam").setKey("fb:sam").build(),
                        conversationTitle = "Weekend Trip",
                        isGroup = false, // Title vs sender mismatch still flags group
                        text = "Grabbed snacks"
                    )
                },
                tag = null,
                expectedDedupeKey = "com.facebook.orca|conv:weekend trip"
            ),
            AppFixture(
                packageName = "com.google.android.apps.messaging",
                contactName = "+1 555-0100",
                expectedGroup = false,
                buildNotification = {
                    buildMessagingNotification(
                        self = self,
                        sender = Person.Builder().setName("+1 555-0100").build(),
                        conversationTitle = null,
                        isGroup = false,
                        text = "Call me later"
                    )
                },
                expectedDedupeKey = "com.google.android.apps.messaging|tag:thread-1"
            ),
            AppFixture(
                packageName = "com.samsung.android.messaging",
                contactName = "Mom",
                expectedGroup = false,
                buildNotification = {
                    buildLegacyTextNotification(
                        title = "Mom (2 new messages)",
                        text = "Did you leave yet?",
                        replyTitle = "Reply"
                    )
                },
                tag = null,
                expectedDedupeKey = "com.samsung.android.messaging|contact:mom"
            ),
            AppFixture(
                packageName = "com.android.messaging",
                contactName = "+1 555-0102",
                expectedGroup = false,
                buildNotification = {
                    buildLegacyTextNotification(
                        title = "+1 555-0102",
                        text = "ETA?",
                        replyTitle = "Reply"
                    )
                },
                tag = null,
                expectedDedupeKey = "com.android.messaging|contact:+1 555-0102"
            )
        )

        val expectedPackages = SupportedMessagingPackages.supportedApps.map { it.packageName }.toSet()
        assertEquals(expectedPackages, fixtures.map { it.packageName }.toSet())

        for (fixture in fixtures) {
            val notification = fixture.buildNotification()
            val sbn = buildStatusBarNotification(
                packageName = fixture.packageName,
                tag = fixture.tag,
                id = 500,
                notification = notification,
                postTime = 1_700_000_000_000L
            )
            val extractedContact = listener.extractContactName(
                fixture.packageName,
                notification,
                notification.extras
            )
            assertEquals("contact mismatch for ${fixture.packageName}", fixture.contactName, extractedContact)
            assertEquals(
                "group mismatch for ${fixture.packageName}",
                fixture.expectedGroup,
                listener.isLikelyGroupConversation(fixture.packageName, notification, notification.extras)
            )
            assertFalse(
                "self-message false positive for ${fixture.packageName}",
                listener.isSelfMessage(notification, notification.extras, extractedContact!!)
            )
            assertNotNull(
                "missing reply action for ${fixture.packageName}",
                listener.findReplyAction(notification)
            )
            assertEquals(
                "dedupe key mismatch for ${fixture.packageName}",
                fixture.expectedDedupeKey,
                listener.buildDedupeKey(sbn, notification.extras, extractedContact)
            )
        }
    }

    @Test
    fun buildDedupeKey_stripsUnreadSuffixFromConversationTitleWhenTagIsNull() {
        val self = Person.Builder().setName("Me").build()
        val mom = Person.Builder().setName("Mom").build()
        val dad = Person.Builder().setName("Dad").build()

        val firstNotif = buildMessagingNotification(
            self = self,
            sender = mom,
            conversationTitle = "Family (1 new message)",
            isGroup = true,
            text = "Hi"
        )
        val secondNotif = buildMessagingNotification(
            self = self,
            sender = dad,
            conversationTitle = "Family (2 new messages)",
            isGroup = true,
            text = "Hello"
        )

        val sbn1 = buildStatusBarNotification("com.whatsapp.w4b", null, 1, firstNotif)
        val sbn2 = buildStatusBarNotification("com.whatsapp.w4b", null, 1, secondNotif)

        assertEquals(
            "com.whatsapp.w4b|conv:family",
            listener.buildDedupeKey(sbn1, firstNotif.extras, "Family")
        )
        assertEquals(
            listener.buildDedupeKey(sbn1, firstNotif.extras, "Family"),
            listener.buildDedupeKey(sbn2, secondNotif.extras, "Family")
        )
    }

    @Test
    fun legacyExtras_extractsContactWithUnreadSuffixAndDetectsExtraSelfDisplayName() {
        val notification = buildLegacyTextNotification(
            title = "Alex (3 messages)",
            text = "Are we still on?",
            selfDisplayName = "Alex"
        )

        assertEquals("Alex", listener.extractContactName("com.samsung.android.messaging", notification, notification.extras))
        assertTrue(listener.isSelfMessage(notification, notification.extras, "Alex"))

        val sbn = buildStatusBarNotification("com.samsung.android.messaging", null, 9, notification, postTime = 55_000L)
        val snapshot = listener.extractMessageSnapshot(sbn, notification.extras)
        assertEquals(55_000L, snapshot.postTimeMs)
        assertNotNull(snapshot.contentSignature)
    }

    @Test
    fun findReplyAction_supportsWearableExtenderLocalizedBalasAndSkipsNonReplyActions() {
        val replyPending = PendingIntent.getBroadcast(
            context, 10, Intent("com.test.REPLY"), PendingIntent.FLAG_MUTABLE
        )
        val genericAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_edit),
            "Comment",
            replyPending
        ).addRemoteInput(RemoteInput.Builder("comment_key").build()).build()

        val balasAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            "Balas",
            replyPending
        ).addRemoteInput(RemoteInput.Builder("balas_key").build()).build()

        val notifLocalized = Notification.Builder(context, "test")
            .addAction(genericAction)
            .addAction(balasAction)
            .build()
        assertEquals("Balas", listener.findReplyAction(notifLocalized)?.title?.toString())

        val wearableOnlyNotif = Notification.Builder(context, "test")
            .extend(Notification.WearableExtender().addAction(balasAction))
            .build()
        assertEquals("Balas", listener.findReplyAction(wearableOnlyNotif)?.title?.toString())

        val ongoingCall = Notification.Builder(context, "test")
            .setContentTitle("Ongoing voice call")
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
                    "Hang up",
                    PendingIntent.getBroadcast(context, 11, Intent("com.test.HANGUP"), PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
            .build()
        assertEquals(null, listener.findReplyAction(ongoingCall))
    }

    private fun buildMessagingNotification(
        self: Person,
        sender: Person,
        conversationTitle: String?,
        isGroup: Boolean,
        text: String,
        useWearableReply: Boolean = false
    ): Notification {
        val style = Notification.MessagingStyle(self)
            .setGroupConversation(isGroup)
            .addMessage(text, 1_700_000_000_000L, sender)
        if (conversationTitle != null) {
            style.setConversationTitle(conversationTitle)
        }
        val replyPending = PendingIntent.getBroadcast(
            context, 21, Intent("com.test.REPLY"), PendingIntent.FLAG_MUTABLE
        )
        val replyAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            "Reply",
            replyPending
        )
            .addRemoteInput(RemoteInput.Builder("reply_key").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .build()

        val builder = Notification.Builder(context, "test")
            .setContentTitle(conversationTitle ?: sender.name)
            .setStyle(style)
        if (useWearableReply) {
            builder.extend(Notification.WearableExtender().addAction(replyAction))
        } else {
            builder.addAction(replyAction)
        }
        return builder.build()
    }

    private fun buildLegacyTextNotification(
        title: String,
        text: String,
        replyTitle: String = "Reply",
        selfDisplayName: String? = null
    ): Notification {
        val replyPending = PendingIntent.getBroadcast(
            context, 22, Intent("com.test.REPLY_LEGACY"), PendingIntent.FLAG_MUTABLE
        )
        val replyAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            replyTitle,
            replyPending
        )
            .addRemoteInput(RemoteInput.Builder("sms_reply").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .build()

        val builder = Notification.Builder(context, "test")
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(1_700_000_000_000L)
            .addAction(replyAction)
        if (selfDisplayName != null) {
            val extras = android.os.Bundle().apply {
                @Suppress("DEPRECATION")
                putCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME, selfDisplayName)
            }
            builder.addExtras(extras)
        }
        return builder.build()
    }

    @Suppress("DEPRECATION")
    private fun buildStatusBarNotification(
        packageName: String,
        tag: String?,
        id: Int,
        notification: Notification,
        postTime: Long = 1_700_000_000_000L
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
