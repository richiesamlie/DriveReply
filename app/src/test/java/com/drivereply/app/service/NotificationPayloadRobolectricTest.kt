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
}
