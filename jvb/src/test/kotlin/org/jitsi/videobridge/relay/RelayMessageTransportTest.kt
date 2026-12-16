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
import io.mockk.mockkObject
import io.mockk.verify
import org.eclipse.jetty.websocket.api.Session
import org.eclipse.jetty.websocket.core.CloseStatus
import org.jitsi.utils.logging2.createLogger
import org.jitsi.videobridge.datachannel.DataChannel
import org.jitsi.videobridge.message.ConnectionStats
import org.jitsi.videobridge.message.ForwardedSourcesMessage
import org.jitsi.videobridge.websocket.ColibriWebSocket

class RelayMessageTransportTest : ShouldSpec() {
    override fun isolationMode() = IsolationMode.InstancePerLeaf

    init {
        context("A passive relay") {
            should("wait for the peer to reconnect after an unexpected WebSocket close") {
                val transport = RelayMessageTransport(mockk(relaxed = true), mockk(relaxed = true), createLogger())
                val ws = mockk<ColibriWebSocket>(relaxed = true)
                transport.webSocketConnected(ws)
                transport.isConnected shouldBe true

                transport.webSocketClosed(ws, 1006, "connection lost")
                transport.isConnected shouldBe false

                transport.webSocketConnected(mockk(relaxed = true))
                transport.isConnected shouldBe true
            }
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

        context("A closed relay transport") {
            val relay = mockk<Relay>(relaxed = true)
            val transport = RelayMessageTransport(relay, mockk(relaxed = true), createLogger())

            should("close a late WebSocket without making it active or sending a ServerHello") {
                val session = mockk<Session>(relaxed = true)
                val ws = mockk<ColibriWebSocket>(relaxed = true) {
                    every { this@mockk.session } returns session
                }

                transport.close()
                transport.webSocketConnected(ws)

                transport.isConnected shouldBe false
                verify(exactly = 1) { session.close(CloseStatus.SHUTDOWN, RelayMessageTransport.RELAY_CLOSED, any()) }
                verify(exactly = 0) { ws.sendString(any()) }
                verify(exactly = 0) { relay.relayMessageTransportConnected() }
            }
            should("ignore a request to connect a client WebSocket") {
                val client = RelayMessageTransport.webSocketClient
                mockkObject(client) {
                    every { client.connect(any(), any(), any()) } returns mockk()

                    transport.close()
                    transport.connectToWebsocket("wss://example.org/relay")

                    verify(exactly = 0) { client.connect(any(), any(), any()) }
                    transport.isActive shouldBe false
                }
            }
            should("ignore a late WebSocket close callback even when there is no reconnect URL") {
                transport.close()
                transport.webSocketClosed(mockk(), CloseStatus.NORMAL, "closed")

                transport.isConnected shouldBe false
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
