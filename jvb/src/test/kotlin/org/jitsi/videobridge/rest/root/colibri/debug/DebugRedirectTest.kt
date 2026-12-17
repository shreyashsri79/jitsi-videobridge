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

package org.jitsi.videobridge.rest.root.colibri.debug

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import jakarta.ws.rs.core.Application
import org.eclipse.jetty.http.HttpStatus
import org.glassfish.jersey.client.ClientConfig
import org.glassfish.jersey.client.ClientProperties
import org.glassfish.jersey.server.ResourceConfig
import org.glassfish.jersey.test.JerseyTest
import org.junit.Test

class DebugRedirectTest : JerseyTest() {
    private val statsUrl = "/colibri/debug/stats"

    override fun configure(): Application = ResourceConfig().register(Debug::class.java)

    override fun configureClient(config: ClientConfig) {
        config.property(ClientProperties.FOLLOW_REDIRECTS, false)
    }

    @Test
    fun testRedirectWithFull() {
        target(statsUrl).queryParam("full", "true").request().get().use { resp ->
            resp.status shouldBe HttpStatus.MOVED_PERMANENTLY_301
            resp.location.toString() shouldEndWith "/debug/stats?full=true"
        }
    }

    @Test
    fun testRedirectWithoutFull() {
        target(statsUrl).request().get().use { resp ->
            resp.status shouldBe HttpStatus.MOVED_PERMANENTLY_301
            resp.location.path shouldEndWith "/debug/stats"
            resp.location.rawQuery shouldBe null
        }
    }
}
