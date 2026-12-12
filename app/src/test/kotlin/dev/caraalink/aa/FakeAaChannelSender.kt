package dev.caraalink.aa

import java.util.concurrent.CopyOnWriteArrayList

/** Records everything the AV-ack / touch senders try to send, for assertions. */
class FakeAaChannelSender : AaChannelSender {

    data class Specific(val channelId: Int, val messageId: Int, val body: ByteArray)
    data class Control(val messageId: Int, val body: ByteArray)

    val specific = CopyOnWriteArrayList<Specific>()
    val control = CopyOnWriteArrayList<Control>()

    override fun sendChannelSpecific(channelId: Int, messageId: Int, body: ByteArray) {
        specific += Specific(channelId, messageId, body.copyOf())
    }

    override fun sendControlEncrypted(messageId: Int, body: ByteArray) {
        control += Control(messageId, body.copyOf())
    }
}
