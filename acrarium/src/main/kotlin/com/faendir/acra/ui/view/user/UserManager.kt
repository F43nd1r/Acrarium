/*
 * (C) Copyright 2020-2024 Lukas Morawietz (https://github.com/F43nd1r)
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

import com.faendir.acra.i18n.Messages
import com.faendir.acra.i18n.TranslatableText
import com.faendir.acra.mcp.McpCredentials
import com.faendir.acra.mcp.McpServerConfiguration.Companion.MCP_PATH
import com.faendir.acra.mcp.McpUserService
import com.faendir.acra.navigation.View
import com.faendir.acra.persistence.app.AppName
import com.faendir.acra.persistence.app.AppRepository
import com.faendir.acra.persistence.user.Permission
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.persistence.user.UserAuthorities
import com.faendir.acra.persistence.user.UserRepository
import com.faendir.acra.security.RequiresRole
import com.faendir.acra.security.SecurityUtils
import com.faendir.acra.ui.component.HasAcrariumTitle
import com.faendir.acra.ui.component.Translatable
import com.faendir.acra.ui.component.dialog.ValidatedField
import com.faendir.acra.ui.component.dialog.closeButton
import com.faendir.acra.ui.component.dialog.confirmButtons
import com.faendir.acra.ui.component.dialog.createButton
import com.faendir.acra.ui.component.dialog.showFluentDialog
import com.faendir.acra.ui.component.grid.BasicLayoutPersistingFilterableGrid
import com.faendir.acra.ui.component.grid.column
import com.faendir.acra.ui.component.grid.renderer.ButtonRenderer
import com.faendir.acra.ui.ext.basicLayoutPersistingFilterableGrid
import com.faendir.acra.ui.ext.content
import com.faendir.acra.ui.ext.translatableText
import com.faendir.acra.ui.view.main.MainView
import com.vaadin.flow.component.Component
import com.vaadin.flow.component.Composite
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.checkbox.Checkbox
import com.vaadin.flow.component.checkbox.CheckboxGroup
import com.vaadin.flow.component.combobox.ComboBox
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.html.Pre
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.component.orderedlayout.FlexLayout
import com.vaadin.flow.data.renderer.ComponentRenderer
import com.vaadin.flow.router.Route
import com.vaadin.flow.server.VaadinServletRequest
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

private typealias UserGrid = BasicLayoutPersistingFilterableGrid<UserAuthorities, Nothing, UserAuthorities.Sort>

@View
@Route(value = "user-manager", layout = MainView::class)
@RequiresRole(Role.ADMIN)
class UserManager(
    private val userRepository: UserRepository,
    private val appRepository: AppRepository,
    private val mcpUserService: McpUserService,
) : Composite<FlexLayout>(), HasAcrariumTitle {
    init {
        val apps = appRepository.getAllNames()
        content {
            flexDirection = FlexLayout.FlexDirection.COLUMN
            setSizeFull()
            basicLayoutPersistingFilterableGrid(userRepository.getProvider()) {
                setWidthFull()
                setSelectionMode(Grid.SelectionMode.NONE)
                usernameColumn()
                column(ComponentRenderer { user: UserAuthorities ->
                    Checkbox(user.roles.contains(Role.ADMIN)).apply {
                        addValueChangeListener {
                            userRepository.setRole(user.username, Role.ADMIN, it.value)
                            dataProvider.refreshAll()
                        }
                        isEnabled = user.username != SecurityUtils.getUsername()
                    }
                }) {
                    setCaption(Messages.ADMIN)
                }
                column(ComponentRenderer { user: UserAuthorities ->
                    Checkbox(user.roles.contains(Role.API)).apply {
                        addValueChangeListener {
                            userRepository.setRole(user.username, Role.API, it.value)
                            if (user.username == SecurityUtils.getUsername()) {
                                SecurityUtils.setAuthorities(userRepository.getAuthorities(user.username))
                            }
                            dataProvider.refreshAll()
                        }
                    }
                }) {
                    setCaption(Messages.API)
                }
                appColumns(apps) { user, app ->
                    ComboBox(null, *Permission.Level.values()).apply {
                        value = user.getPermissionLevel(app.id)
                        addValueChangeListener {
                            userRepository.setPermission(user.username, app.id, it.value)
                            dataProvider.refreshAll()
                        }
                    }
                }
                deleteUserColumn()
                appendFooterRow().getCell(columns[0]).component = Translatable.createButton(Messages.NEW_USER) {
                    showFluentDialog {
                        val name = Translatable.createTextField(Messages.USERNAME)
                        val password = Translatable.createPasswordField(Messages.PASSWORD)
                        header(Messages.NEW_USER)
                        validatedField(ValidatedField.of(name).addValidator({ it.isNotEmpty() }, Messages.USERNAME_EMPTY))
                        validatedField(ValidatedField.of(password).addValidator({ it.isNotEmpty() }, Messages.PASSWORD_EMPTY))
                        validatedField(
                            ValidatedField.of(Translatable.createPasswordField(Messages.REPEAT_PASSWORD))
                                .addValidator({ it == password.content.value }, Messages.PASSWORDS_NOT_MATCHING)
                        )
                        createButton {
                            userRepository.create(name.content.value, password.content.value, null, Role.USER)
                            dataProvider.refreshAll()
                        }
                    }
                }
            }
            mcpUserSection(apps)
        }
    }

    /**
     * MCP users are technical users used by agents to read app information via the MCP endpoint.
     * Each MCP user can only access the apps checked here.
     */
    private fun FlexLayout.mcpUserSection(apps: List<AppName>) {
        add(Translatable.createH3(Messages.MCP_USERS))
        add(Translatable.createP(Messages.MCP_USERS_DESCRIPTION))
        basicLayoutPersistingFilterableGrid(userRepository.getProvider(Role.MCP)) {
            setId(MCP_GRID_ID)
            setWidthFull()
            setSelectionMode(Grid.SelectionMode.NONE)
            usernameColumn()
            appColumns(apps) { user, app ->
                Checkbox(user.getPermissionLevel(app.id) >= Permission.Level.VIEW).apply {
                    addValueChangeListener {
                        userRepository.setPermission(user.username, app.id, if (it.value) Permission.Level.VIEW else Permission.Level.NONE)
                    }
                }
            }
            buttonColumn(VaadinIcon.KEY, { setTooltipText(getTranslation(Messages.REGENERATE_PASSWORD)) }) { user ->
                showFluentDialog {
                    translatableText(Messages.REGENERATE_PASSWORD_CONFIRM, user.username)
                    confirmButtons {
                        showMcpCredentials(mcpUserService.regeneratePassword(user.username))
                    }
                }
            }
            deleteUserColumn()
            appendFooterRow().getCell(columns[0]).component = Translatable.createButton(Messages.NEW_MCP_USER) {
                showFluentDialog {
                    header(Messages.NEW_MCP_USER)
                    val name = Translatable.createTextField(Messages.USERNAME)
                    validatedField(
                        ValidatedField.of(name)
                            .addValidator({ it.isNotEmpty() }, Messages.USERNAME_EMPTY)
                            .addValidator({ McpUserService.isValidUsername(it) }, Messages.USERNAME_INVALID)
                            .addValidator({ !userRepository.exists(it.lowercase()) }, Messages.USERNAME_TAKEN)
                    )
                    val appSelection = CheckboxGroup<AppName>().apply {
                        label = getTranslation(Messages.MCP_APP_ACCESS)
                        setItems(apps)
                        setItemLabelGenerator { it.name }
                    }
                    add(appSelection)
                    createButton {
                        mcpUserService.create(name.content.value, appSelection.value.map { it.id })?.let { showMcpCredentials(it) }
                        dataProvider.refreshAll()
                    }
                }
            }
        }
    }

    private fun UserGrid.usernameColumn() {
        column({ it.username }) {
            setSortable(UserAuthorities.Sort.USERNAME)
            setCaption(Messages.USERNAME)
            flexGrow = 1
        }
    }

    private fun UserGrid.appColumns(apps: List<AppName>, createComponent: (UserAuthorities, AppName) -> Component) {
        for (app in apps) {
            column(ComponentRenderer { user: UserAuthorities -> createComponent(user, app) }) {
                setCaption(Messages.ACCESS_PERMISSION, app.name)
            }
        }
    }

    private fun UserGrid.buttonColumn(icon: VaadinIcon, onCreate: Button.(UserAuthorities) -> Unit, onClick: (UserAuthorities) -> Unit) {
        column(ButtonRenderer(icon, onCreate, onClick)) {
            width = "50px"
            isAutoWidth = false
        }
    }

    private fun UserGrid.deleteUserColumn() {
        buttonColumn(VaadinIcon.TRASH, { isEnabled = it.username != SecurityUtils.getUsername() }) { user ->
            showFluentDialog {
                translatableText(Messages.DELETE_USER_CONFIRM, user.username)
                confirmButtons {
                    userRepository.delete(user.username)
                    dataProvider.refreshAll()
                }
            }
        }
    }

    private fun showMcpCredentials(credentials: McpCredentials) {
        val url = mcpUrl()
        showFluentDialog {
            header(Messages.MCP_USERS)
            add(Translatable.createP(Messages.MCP_CONFIGURATION_LABEL))
            add(
                Pre(
                    """
                    URL: $url
                    Username: ${credentials.username}
                    Password: ${credentials.rawPassword}
                    Authorization: ${credentials.authorizationHeader}

                    Claude Code:
                    claude mcp add --transport http acrarium $url --header "Authorization: ${credentials.authorizationHeader}"
                    """.trimIndent()
                )
            )
            closeButton()
        }
    }

    /**
     * best guess of the public url of the MCP endpoint, might need to be adjusted when running behind a proxy
     */
    private fun mcpUrl(): String = VaadinServletRequest.getCurrent()?.httpServletRequest
        ?.let { ServletUriComponentsBuilder.fromContextPath(it).path("/$MCP_PATH").toUriString() }
        ?: "/$MCP_PATH"

    override val title = TranslatableText(Messages.USER_MANAGER)

    companion object {
        const val MCP_GRID_ID = "mcpUserGrid"
    }
}
