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
package com.faendir.acra.ui.component

import com.faendir.acra.common.UiParams
import com.faendir.acra.common.UiTest
import com.faendir.acra.persistence.TestDataBuilder
import com.faendir.acra.persistence.user.Permission
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.ui.view.bug.BugView
import com.faendir.acra.ui.view.bug.tabs.ReportBugTab
import com.faendir.acra.ui.view.installation.InstallationView
import com.faendir.acra.ui.view.installation.tabs.ReportInstallationTab
import com.github.mvysny.kaributesting.v10._find
import com.github.mvysny.kaributesting.v10._get
import com.vaadin.flow.component.UI
import com.vaadin.flow.router.RouteParameters
import com.vaadin.flow.router.RouterLink
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.springframework.beans.factory.annotation.Autowired
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNull
import java.util.*

class AppPathNavigationTest(
    @Autowired private val testDataBuilder: TestDataBuilder,
) : UiTest() {
    private val payload = "Error.<img src=x onerror=alert(1)>"
    private val appId = testDataBuilder.createApp()
    private val bugId = testDataBuilder.createBug(appId, title = payload)

    init {
        testDataBuilder.createReport(appId, bugId)
    }

    override fun setup() = UiParams(
        route = ReportBugTab::class,
        routeParameters = BugView.getNavigationParams(appId, bugId),
        requiredAuthorities = setOf(Role.USER, Permission(appId, Permission.Level.VIEW))
    )

    @Test
    fun `bug title stays text after navigation and locale changes`() {
        assertSafeBreadcrumb(payload)
        UI.getCurrent().locale = Locale.GERMAN
        assertSafeBreadcrumb(payload)
        UI.getCurrent().locale = Locale.ENGLISH
        assertSafeBreadcrumb(payload)
    }

    @Test
    fun `installation route parameter stays text`() {
        UI.getCurrent().navigate(
            ReportInstallationTab::class.java,
            RouteParameters(InstallationView.getNavigationParams(appId, payload))
        )
        assertSafeBreadcrumb(payload)
    }

    @TestFactory
    fun `breadcrumb preserves empty and dotted titles`() = listOf(
        "empty title" to "",
        "leading trailing and repeated dots" to ".a..",
        "markup and dots" to "Error.<img src=x onerror=alert(1)> & 'quoted' \"text\".end"
    ).map { [name, title] ->
        DynamicTest.dynamicTest(name) {
            val id = testDataBuilder.createBug(appId, title = title)
            testDataBuilder.createReport(appId, id)
            UI.getCurrent().navigate(ReportBugTab::class.java, RouteParameters(BugView.getNavigationParams(appId, id)))
            assertSafeBreadcrumb(title)
        }
    }

    private fun assertSafeBreadcrumb(text: String) {
        val link = _get<AppPath>()._find<RouterLink>().single { it.text == text }
        expectThat(link.element.getProperty("innerHTML")).isNull()
        expectThat(link.element.children.filter { !it.isTextNode }.map { it.tag }.toList())
            .isEqualTo(List(text.count { it == '.' }) { "wbr" })
        expectThat(link.element.children.map { if (it.isTextNode) it.text else "<${it.tag}>" }.toList().joinToString(""))
            .isEqualTo(text.replace(".", ".<wbr>"))
    }
}
