/*
 * Copyright @ 2026 - present 8x8, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jitsi.videobridge.relay

import io.kotest.core.spec.IsolationMode
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.eclipse.jetty.websocket.api.Session
import org.eclipse.jetty.websocket.core.CloseStatus
import org.jitsi.utils.logging2.createLogger
import org.jitsi.videobridge.datachannel.DataChannel
import org.jitsi.videobridge.message.ConnectionStats
import org.jitsi.videobridge.message.ForwardedSourcesMessage
import org.jitsi.videobridge.util.TaskPools
import org.jitsi.videobridge.websocket.ColibriWebSocket
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture

class RelayMessageTransportTest : ShouldSpec() {
    override fun isolationMode() = IsolationMode.InstancePerLeaf

    /** Capture the keepalive task without waiting for the ping interval. */
    private fun openSocket(ws: ColibriWebSocket, session: Session): ScheduledFuture<*> {
        val pinger = mockk<ScheduledFuture<*>>(relaxed = true)
        val scheduler = mockk<ScheduledExecutorService> {
            every { scheduleAtFixedRate(any(), any(), any(), any()) } returns pinger
        }
        val previous = TaskPools.SCHEDULED_POOL
        try {
            TaskPools.SCHEDULED_POOL = scheduler
            ws.onWebSocketOpen(session)
        } finally {
            TaskPools.SCHEDULED_POOL = previous
        }
        return pinger
    }

    init {
        should("cancel the pinger without reconnecting when a passive relay loses its websocket") {
            val transport = RelayMessageTransport(mockk(relaxed = true), mockk(relaxed = true), createLogger())
            val ws = ColibriWebSocket("relay", transport)
            val pinger = openSocket(ws, mockk(relaxed = true))
            transport.isConnected shouldBe true

            ws.onWebSocketClose(CloseStatus.NORMAL, "peer closed")

            transport.isConnected shouldBe false
            verify { pinger.cancel(any()) }
        }
        should("cancel the pinger on relay shutdown before the websocket close callback") {
            val transport = RelayMessageTransport(mockk(relaxed = true), mockk(relaxed = true), createLogger())
            val session = mockk<Session>(relaxed = true)
            val ws = ColibriWebSocket("relay", transport)
            val pinger = openSocket(ws, session)

            transport.close()

            verify { session.close(CloseStatus.SHUTDOWN, RelayMessageTransport.RELAY_CLOSED, any()) }
            verify { pinger.cancel(any()) }
            ws.onWebSocketClose(CloseStatus.NORMAL, "peer closed")
            transport.isConnected shouldBe false
        }
        should("close a websocket that opens after relay shutdown and cancel its pinger") {
            val transport = RelayMessageTransport(mockk(relaxed = true), mockk(relaxed = true), createLogger())
            val session = mockk<Session>(relaxed = true)
            transport.close()

            val pinger = openSocket(ColibriWebSocket("relay", transport), session)

            transport.isConnected shouldBe false
            verify { session.close(CloseStatus.SHUTDOWN, RelayMessageTransport.RELAY_CLOSED, any()) }
            verify { pinger.cancel(any()) }
        }

        context("A relay websocket awaiting its session") {
            val transport = RelayMessageTransport(mockk(relaxed = true), mockk(relaxed = true), createLogger())
            val webSocket = mockk<ColibriWebSocket>(relaxed = true) {
                every { session } returns null
            }
            transport.webSocketConnected(webSocket)
            val message = ConnectionStats(1000)

            should("stay disconnected and drop messages when no data channel is available") {
                transport.isConnected shouldBe false
                transport.sendMessage(message)
                transport.debugState["numOutgoingMessagesDropped"].asInt() shouldBe 1
                transport.debugState["sent_counts"].has("ConnectionStats") shouldBe false
            }
            should("send through a ready data channel") {
                val dataChannel = mockk<DataChannel>(relaxed = true) {
                    every { isReady } returns true
                    every { sendString(any()) } returns true
                }
                transport.setDataChannel(dataChannel)

                transport.isConnected shouldBe true
                transport.sendMessage(message)
                verify(exactly = 1) { dataChannel.sendString(message.toJson()) }
                verify(exactly = 0) { webSocket.sendString(message.toJson()) }
                transport.debugState["sent_counts"]["ConnectionStats"].asLong() shouldBe 1
            }
            should("send through the websocket once the session is available") {
                every { webSocket.session } returns mockk()

                transport.isConnected shouldBe true
                transport.sendMessage(message)
                verify(exactly = 1) { webSocket.sendString(message.toJson()) }
                transport.debugState["sent_counts"]["ConnectionStats"].asLong() shouldBe 1
            }
        }

        context("Messages that the data channel does not accept") {
            val transport = RelayMessageTransport(mockk(relaxed = true), mockk(relaxed = true), createLogger())
            // The transport keeps only a weak reference to the data channel.
            val dataChannel = mockk<DataChannel>(relaxed = true) {
                every { isReady } returns true
                every { sendString(any()) } returns true
            }
            transport.setDataChannel(dataChannel)

            should("not be reported when the data channel accepts every message") {
                transport.sendMessage(ConnectionStats(1000))
                transport.droppedMessagesSummary() shouldBe null
                transport.debugState["sent_counts"]["ConnectionStats"].asLong() shouldBe 1
            }
            should("be counted by type, and not as sent") {
                transport.sendMessage(ConnectionStats(1000))
                every { dataChannel.sendString(any()) } returns false
                repeat(3) { transport.sendMessage(ConnectionStats(1000)) }
                transport.sendMessage(ForwardedSourcesMessage(emptyList()))

                transport.droppedMessagesSummary() shouldBe
                    "The data channel did not accept 4 messages, by type: {ConnectionStats=3, ForwardedSourcesMessage=1}"
                val debugState = transport.debugState
                debugState["data_channel_dropped_counts"]["ConnectionStats"].asLong() shouldBe 3
                debugState["data_channel_dropped_counts"]["ForwardedSourcesMessage"].asLong() shouldBe 1
                debugState["sent_counts"]["ConnectionStats"].asLong() shouldBe 1
                debugState["sent_counts"].has("ForwardedSourcesMessage") shouldBe false
            }
        }
    }
}
