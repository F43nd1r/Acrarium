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
package com.faendir.acra.ui.view.user

import com.faendir.acra.common.UiParams
import com.faendir.acra.common.UiTest
import com.faendir.acra.mcp.McpUserService
import com.faendir.acra.persistence.TestDataBuilder
import com.faendir.acra.persistence.user.Role
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._size
import com.vaadin.flow.component.grid.Grid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import java.util.*

class UserManagerTest(
    @Autowired private val mcpUserService: McpUserService,
    @Autowired private val testDataBuilder: TestDataBuilder,
) : UiTest() {
    override fun setup() = UiParams(
        route = UserManager::class,
        requiredAuthorities = setOf(Role.USER, Role.ADMIN)
    )

    @Test
    fun `should list mcp users`() {
        val before = _get<Grid<*>> { id = UserManager.MCP_GRID_ID }._size()
        com.faendir.acra.withAuth(Role.ADMIN) {
            mcpUserService.create("mcp-${UUID.randomUUID()}", listOf(testDataBuilder.createApp()))
        }
        reload()

        expectThat(_get<Grid<*>> { id = UserManager.MCP_GRID_ID }._size()).isEqualTo(before + 1)
    }
}
