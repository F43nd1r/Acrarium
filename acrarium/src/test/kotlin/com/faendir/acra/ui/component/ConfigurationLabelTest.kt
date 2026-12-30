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
import com.faendir.acra.common.captionId
import com.faendir.acra.i18n.Messages
import com.faendir.acra.persistence.app.Reporter
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.ui.view.AboutView
import com.faendir.acra.ui.view.Overview
import com.github.mvysny.kaributesting.v10._click
import com.github.mvysny.kaributesting.v10._get
import com.github.mvysny.kaributesting.v10._value
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.textfield.TextField
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import java.util.*

@TestPropertySource(properties = ["server.context-path=https://example.test/<img src=x onerror=alert(1)>"])
class ConfigurationLabelTest(
    @Autowired private val configurationLabelFactory: ConfigurationLabel.Factory,
) : UiTest() {
    override fun setup() = UiParams(route = AboutView::class, requiredAuthorities = setOf(Role.USER))

    @Test
    fun `configuration values render as text inside the translated markup`() {
        UI.getCurrent().locale = Locale.ENGLISH
        val label = configurationLabelFactory.create(Reporter("<img src=x onerror=alert(2)>", "<script>alert(3)</script> & \"password\""))
        UI.getCurrent().add(label)

        val expected = listOf(
            "Take note of the following ACRA configuration. It cannot be viewed later:<br><pre>initAcra {",
            "\treportFormat = StringFormat.JSON",
            "\thttpSender {",
            "\t\turi = \"https://example.test/&lt;img src=x onerror=alert(1)&gt;/report\" /*best guess, you may need to adjust this*/",
            "\t\tbasicAuthLogin = \"&lt;img src=x onerror=alert(2)&gt;\"",
            "\t\tbasicAuthPassword = \"&lt;script&gt;alert(3)&lt;/script&gt; &amp; &quot;password&quot;\"",
            "\t\thttpMethod = HttpSender.Method.POST",
            "\t}",
            "}</pre>"
        ).joinToString("\n")
        expectThat(label.element.getProperty("innerHTML")).isEqualTo(expected)
    }

    @Test
    fun `new app dialog shows the reporter configuration`() {
        withAuth(Role.ADMIN) {
            UI.getCurrent().navigate(Overview::class.java)
            _get<Translatable<Button>> { captionId = Messages.NEW_APP }.content._click()
            _get<Translatable<TextField>> { captionId = Messages.NAME }.content._value = "test app"
            _get<Translatable<Button>> { captionId = Messages.CREATE }.content._click()

            expectThat(requireNotNull(_get<ConfigurationLabel>().element.getProperty("innerHTML"))).contains("basicAuthLogin")
        }
    }
}
