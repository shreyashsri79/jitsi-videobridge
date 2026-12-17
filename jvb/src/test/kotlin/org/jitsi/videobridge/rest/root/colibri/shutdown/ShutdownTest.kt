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

package org.jitsi.videobridge.rest.root.colibri.shutdown

import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import jakarta.ws.rs.client.Entity
import jakarta.ws.rs.core.Application
import org.eclipse.jetty.http.HttpStatus
import org.glassfish.jersey.server.ResourceConfig
import org.glassfish.jersey.test.JerseyTest
import org.jitsi.videobridge.Videobridge
import org.jitsi.videobridge.rest.MockBinder
import org.junit.Test

class ShutdownTest : JerseyTest() {
    private lateinit var videobridge: Videobridge

    override fun configure(): Application {
        videobridge = mockk(relaxUnitFun = true)
        return ResourceConfig().apply {
            register(MockBinder(videobridge, Videobridge::class.java))
            register(Shutdown::class.java)
        }
    }

    private fun postShutdown(json: String) =
        target("/colibri/shutdown").request().post(Entity.json(json)).use { it.status }

    @Test
    fun testNullGracefulShutdown() {
        postShutdown("""{"graceful-shutdown": null}""") shouldBe HttpStatus.BAD_REQUEST_400
        verify(exactly = 0) { videobridge.shutdown(any()) }
    }

    @Test
    fun testGracefulShutdown() {
        postShutdown("""{"graceful-shutdown": true}""") shouldBe HttpStatus.OK_200
        verify(exactly = 1) { videobridge.shutdown(true) }
    }

    @Test
    fun testImmediateShutdown() {
        postShutdown("""{"graceful-shutdown": false}""") shouldBe HttpStatus.OK_200
        verify(exactly = 1) { videobridge.shutdown(false) }
    }

    @Test
    fun testMissingGracefulShutdown() {
        postShutdown("{}") shouldBe HttpStatus.BAD_REQUEST_400
        verify(exactly = 0) { videobridge.shutdown(any()) }
    }
}
