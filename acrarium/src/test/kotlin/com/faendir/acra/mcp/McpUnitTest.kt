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
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNull
import strikt.assertions.isTrue
import java.util.Base64

class McpUnitTest {
    @Test
    fun `authorization header should be valid basic auth`() {
        val header = McpCredentials("agent", "secret").authorizationHeader

        expectThat(header.substringBefore(' ')).isEqualTo("Basic")
        expectThat(String(Base64.getDecoder().decode(header.substringAfter(' ')))).isEqualTo("agent:secret")
    }

    @Test
    fun `should validate usernames`() {
        expectThat(McpUserService.isValidUsername("claude-agent_1.0")).isTrue()
        expectThat(McpUserService.isValidUsername("")).isFalse()
        expectThat(McpUserService.isValidUsername("a:b")).isFalse()
        expectThat(McpUserService.isValidUsername("a b")).isFalse()
    }

    @Test
    fun `should parse integer arguments`() {
        val arguments = Arguments(mapOf("int" to 3, "long" to 4L, "double" to 5.0, "string" to "6", "fraction" to 1.5, "text" to "abc"))

        expectThat(arguments.int("int")).isEqualTo(3)
        expectThat(arguments.int("long")).isEqualTo(4)
        expectThat(arguments.int("double")).isEqualTo(5)
        expectThat(arguments.int("string")).isEqualTo(6)
        expectThat(arguments.int("missing")).isNull()
        assertThrows<IllegalArgumentException> { arguments.int("fraction") }
        assertThrows<IllegalArgumentException> { arguments.int("text") }
        assertThrows<IllegalArgumentException> { arguments.requireInt("missing") }
    }

    @Test
    fun `should validate pagination`() {
        expectThat(Arguments(emptyMap()).pagination()).isEqualTo(0 to McpTools.DEFAULT_LIMIT)
        expectThat(Arguments(mapOf("offset" to 10, "limit" to 5)).pagination()).isEqualTo(10 to 5)
        assertThrows<IllegalArgumentException> { Arguments(mapOf("limit" to 0)).pagination() }
        assertThrows<IllegalArgumentException> { Arguments(mapOf("limit" to McpTools.MAX_LIMIT + 1)).pagination() }
        assertThrows<IllegalArgumentException> { Arguments(mapOf("offset" to -1)).pagination() }
    }
}
