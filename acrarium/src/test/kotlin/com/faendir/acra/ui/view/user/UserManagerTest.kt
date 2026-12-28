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
import com.faendir.acra.persistence.user.Permission
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.persistence.user.UserAuthorities
import com.faendir.acra.persistence.user.UserRepository
import com.github.mvysny.kaributesting.v10._findAll
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._getCellComponent
import com.github.mvysny.kaributesting.v10._value
import com.github.mvysny.kaributesting.v10.getSuggestions
import com.vaadin.flow.component.Component
import com.vaadin.flow.component.checkbox.Checkbox
import com.vaadin.flow.component.combobox.ComboBox
import com.vaadin.flow.component.grid.Grid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.containsExactlyInAnyOrder

class UserManagerTest(
    @Autowired private val userRepository: UserRepository,
    @Autowired private val testDataBuilder: TestDataBuilder,
) : UiTest() {
    override fun setup() = UiParams(
        route = UserManager::class,
        requiredAuthorities = setOf(Role.USER, Role.ADMIN)
    )

    @Test
    fun `should be able to grant mcp permission`() {
        val username = testDataBuilder.createUser(roles = arrayOf(Role.USER))
        val appId = testDataBuilder.createApp(name = "app")
        reload()

        @Suppress("UNCHECKED_CAST")
        val permissionSelect = cell(username, Messages.ACCESS_PERMISSION + "app") as ComboBox<Permission.Level>
        expectThat(permissionSelect.getSuggestions()).containsExactly("NONE", "MCP", "VIEW", "EDIT", "ADMIN")

        permissionSelect._value = Permission.Level.MCP

        expectThat(userRepository.getAuthorities(username)).containsExactlyInAnyOrder(Role.USER, Permission(appId, Permission.Level.MCP))
    }

    @Test
    fun `should be able to toggle mcp report content per user`() {
        val username = testDataBuilder.createUser(roles = arrayOf(Role.USER))
        val otherUsername = testDataBuilder.createUser(roles = arrayOf(Role.USER))
        reload()

        (cell(username, Messages.MCP_REPORT_CONTENT) as Checkbox)._value = true
        expectThat(userRepository.getAuthorities(username)).containsExactlyInAnyOrder(Role.USER, Role.MCP_REPORT_CONTENT)
        expectThat(userRepository.getAuthorities(otherUsername)).containsExactly(Role.USER)

        (cell(username, Messages.MCP_REPORT_CONTENT) as Checkbox)._value = false
        expectThat(userRepository.getAuthorities(username)).containsExactly(Role.USER)
    }

    private fun cell(username: String, columnKey: String): Component {
        val grid = _get<Grid<UserAuthorities>>()
        return grid._getCellComponent(grid._findAll().indexOfFirst { it.username == username }, columnKey)
    }
}
