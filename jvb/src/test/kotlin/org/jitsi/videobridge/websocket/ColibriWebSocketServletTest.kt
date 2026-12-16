/*
 * Copyright @ 2026 - Present, 8x8, Inc.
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
package org.jitsi.videobridge.websocket

import io.kotest.core.spec.IsolationMode
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.eclipse.jetty.ee10.websocket.server.JettyServerUpgradeRequest
import org.eclipse.jetty.ee10.websocket.server.JettyServerUpgradeResponse
import org.eclipse.jetty.ee10.websocket.server.JettyWebSocketCreator
import org.eclipse.jetty.ee10.websocket.server.JettyWebSocketServletFactory
import org.jitsi.videobridge.Conference
import org.jitsi.videobridge.Endpoint
import org.jitsi.videobridge.Videobridge
import org.jitsi.videobridge.relay.Relay
import java.net.URI

class ColibriWebSocketServletTest : ShouldSpec() {
    override fun isolationMode() = IsolationMode.InstancePerLeaf

    private val response = mockk<JettyServerUpgradeResponse>(relaxed = true)

    /**
     * A Kotlin function with a non-null parameter throws on null before running its body. A mock does not, so this
     * mimics it: [Endpoint.acceptWebSocket] and [Relay.acceptWebSocket] take a non-null password.
     */
    private fun accept(password: String?, expected: String): Boolean {
        requireNotNull(password) { "Parameter specified as non-null is null" }
        return password == expected
    }

    private fun creator(videobridge: Videobridge): JettyWebSocketCreator {
        val captured = slot<JettyWebSocketCreator>()
        val factory = mockk<JettyWebSocketServletFactory>(relaxed = true)
        every { factory.setCreator(capture(captured)) } returns Unit
        ColibriWebSocketServlet("server-id", videobridge).configure(factory)
        return captured.captured
    }

    private fun request(path: String, query: String?): JettyServerUpgradeRequest {
        val uri = URI("wss", "bridge.example.com", path, query, null)
        return mockk { every { requestURI } returns uri }
    }

    init {
        context("A web socket request for an endpoint") {
            val endpoint = mockk<Endpoint>(relaxed = true) {
                every { acceptWebSocket(any()) } answers { accept(firstArg(), "secret") }
            }
            val conference = mockk<Conference>(relaxed = true) {
                every { getLocalEndpoint("ep1") } returns endpoint
            }
            val videobridge = mockk<Videobridge>(relaxed = true) {
                every { getConference("conf1") } returns conference
            }
            val path = "/colibri-ws/server-id/conf1/ep1"

            should("be rejected with 403 when the password is wrong") {
                creator(videobridge).createWebSocket(request(path, "pwd=wrong"), response).shouldBeNull()
                verify { response.sendError(403, "authentication failed") }
            }
            should("be rejected with 403 when it has no password") {
                creator(videobridge).createWebSocket(request(path, null), response).shouldBeNull()
                verify { response.sendError(403, "authentication failed") }
            }
        }
        context("A web socket request for a relay") {
            val relay = mockk<Relay>(relaxed = true) {
                every { acceptWebSocket(any()) } answers { accept(firstArg(), "secret") }
            }
            val conference = mockk<Conference>(relaxed = true) {
                every { getRelay("relay1") } returns relay
            }
            val videobridge = mockk<Videobridge>(relaxed = true) {
                every { getConference("conf1") } returns conference
            }
            val path = "/colibri-relay-ws/server-id/conf1/relay1"

            should("be rejected with 403 when it has no password") {
                creator(videobridge).createWebSocket(request(path, null), response).shouldBeNull()
                verify { response.sendError(403, "authentication failed") }
            }
        }
    }
}
