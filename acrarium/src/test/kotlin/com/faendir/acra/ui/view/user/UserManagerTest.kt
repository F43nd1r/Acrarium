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
import com.faendir.acra.i18n.Messages
import com.faendir.acra.persistence.TestDataBuilder
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.persistence.user.UserAuthorities
import com.faendir.acra.persistence.user.UserRepository
import com.github.mvysny.kaributesting.v10._findAll
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._getCellComponent
import com.github.mvysny.kaributesting.v10._value
import com.vaadin.flow.component.checkbox.Checkbox
import com.vaadin.flow.component.grid.Grid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class UserManagerTest(
    @Autowired private val userRepository: UserRepository,
    @Autowired private val testDataBuilder: TestDataBuilder,
) : UiTest() {
    override fun setup() = UiParams(
        route = UserManager::class,
        requiredAuthorities = setOf(Role.USER, Role.ADMIN)
    )

    @Test
    fun `should be able to create users which can only use mcp`() {
        val username = testDataBuilder.createUser(roles = arrayOf(Role.USER))
        reload()

        toggle(username, Messages.MCP)
        expectThat(userRepository.getAuthorities(username)).containsExactlyInAnyOrder(Role.USER, Role.MCP)

        toggle(username, Messages.UI_ACCESS)
        expectThat(userRepository.getAuthorities(username)).containsExactly(Role.MCP)
        expectThat(checkbox(username, Messages.UI_ACCESS).value).isFalse()
        expectThat(checkbox(username, Messages.MCP).value).isTrue()
    }

    @Test
    fun `should not be able to lock oneself out`() {
        testDataBuilder.createUser(username = TEST_USER, roles = arrayOf(Role.USER, Role.ADMIN))
        reload()

        expectThat(checkbox(TEST_USER, Messages.UI_ACCESS).isEnabled).isFalse()
        expectThat(checkbox(TEST_USER, Messages.ADMIN).isEnabled).isFalse()
        expectThat(checkbox(TEST_USER, Messages.API).isEnabled).isTrue()
        expectThat(checkbox(TEST_USER, Messages.MCP).isEnabled).isTrue()
    }

    private fun checkbox(username: String, captionId: String): Checkbox {
        val grid = _get<Grid<UserAuthorities>>()
        return grid._getCellComponent(grid._findAll().indexOfFirst { it.username == username }, captionId) as Checkbox
    }

    private fun toggle(username: String, captionId: String) {
        val checkbox = checkbox(username, captionId)
        checkbox._value = !checkbox.value
    }
}
