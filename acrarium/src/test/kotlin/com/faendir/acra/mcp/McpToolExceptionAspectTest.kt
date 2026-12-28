/*
 * (C) Copyright 2026 Lukas Morawietz (https://github.com/F43nd1r)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.faendir.acra.mcp

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.ai.mcp.annotation.McpTool
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory
import org.springframework.security.access.AccessDeniedException
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNull

class McpToolExceptionAspectTest {
    open class TestTool {
        @McpTool
        open fun call(exception: Exception): Unit = throw exception
    }

    private val tool = AspectJProxyFactory(TestTool()).apply {
        isProxyTargetClass = true
        addAspect(McpToolExceptionAspect())
    }.getProxy<TestTool>()

    @Test
    fun `should not expose internals`() {
        val exception = assertThrows<McpToolException> { tool.call(IllegalStateException("select secret from user", RuntimeException("secret"))) }

        expectThat(exception) {
            get { message }.isEqualTo("Internal error")
            get { cause }.isNull()
        }
    }

    @Test
    fun `should not differentiate between missing and denied resources`() {
        val exception = assertThrows<McpToolException> { tool.call(AccessDeniedException("denied")) }

        expectThat(exception.message).isEqualTo(notFoundOrDenied().message)
    }

    @Test
    fun `should pass on messages intended for the agent`() {
        val exception = assertThrows<McpToolException> { tool.call(McpToolException("helpful")) }

        expectThat(exception.message).isEqualTo("helpful")
    }
}
