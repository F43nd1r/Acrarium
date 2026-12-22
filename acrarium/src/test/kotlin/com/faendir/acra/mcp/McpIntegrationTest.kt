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

import com.faendir.acra.annotation.AcrariumTest
import com.faendir.acra.persistence.TestDataBuilder
import com.faendir.acra.persistence.app.AppId
import com.faendir.acra.persistence.bug.BugId
import com.faendir.acra.persistence.user.Permission
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.persistence.user.UserRepository
import com.faendir.acra.withAuth
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.resttestclient.TestRestTemplate
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNotNull
import strikt.assertions.isTrue
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.*
import kotlin.properties.Delegates

@AcrariumTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpIntegrationTest(
    @Autowired private val testDataBuilder: TestDataBuilder,
    @Autowired private val userRepository: UserRepository,
    @Autowired private val mcpUserService: McpUserService,
    @Autowired private val jsonMapper: JsonMapper,
    @LocalServerPort private val port: Int,
) {
    private val url get() = "http://localhost:$port/mcp"
    private lateinit var credentials: McpCredentials
    private var accessibleApp by Delegates.notNull<AppId>()
    private var accessibleBug by Delegates.notNull<BugId>()
    private lateinit var accessibleReport: String
    private var hiddenApp by Delegates.notNull<AppId>()
    private var hiddenBug by Delegates.notNull<BugId>()
    private lateinit var hiddenReport: String

    @BeforeEach
    fun setup() {
        withAuth(Role.ADMIN) {
            accessibleApp = testDataBuilder.createApp()
            accessibleBug = testDataBuilder.createBug(accessibleApp)
            accessibleReport = testDataBuilder.createReport(accessibleApp, accessibleBug, content = """{"REPORT_ID": "x", "LOGCAT": "some log", "ANDROID_VERSION": "14"}""")
            hiddenApp = testDataBuilder.createApp()
            hiddenBug = testDataBuilder.createBug(hiddenApp)
            hiddenReport = testDataBuilder.createReport(hiddenApp, hiddenBug)
            credentials = mcpUserService.create("mcp-${UUID.randomUUID()}", listOf(accessibleApp))!!
        }
    }

    @Test
    fun `should reject unauthenticated requests`() {
        val response = post(TestRestTemplate(), rpc("tools/list"))

        expectThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `should reject wrong password`() {
        val response = post(TestRestTemplate().withBasicAuth(credentials.username, "wrong"), rpc("tools/list"))

        expectThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `should reject users without mcp role`() {
        val username = "user-${UUID.randomUUID()}"
        withAuth(Role.ADMIN) { userRepository.create(username, "password", null, Role.USER, Role.API) }

        val response = post(TestRestTemplate().withBasicAuth(username, "password"), rpc("tools/list"))

        expectThat(response.statusCode).isEqualTo(HttpStatus.FORBIDDEN)
    }

    @Test
    fun `mcp user should not have access to rest api`() {
        val response = mcpTemplate().getForEntity("http://localhost:$port/api/apps", String::class.java)

        expectThat(response.statusCode).isEqualTo(HttpStatus.FORBIDDEN)
    }

    @Test
    fun `should initialize`() {
        val result = request(
            rpc(
                "initialize", mapOf(
                    "protocolVersion" to "2025-06-18",
                    "capabilities" to emptyMap<String, Any>(),
                    "clientInfo" to mapOf("name" to "test", "version" to "1.0")
                )
            )
        )

        expectThat(result["serverInfo"]["name"].asString()).isEqualTo("acrarium")
        expectThat(result["capabilities"]["tools"]).isNotNull()
    }

    @Test
    fun `should list tools`() {
        val result = request(rpc("tools/list"))

        expectThat(result["tools"].items().map { it["name"].asString() }).containsExactlyInAnyOrder(
            "list_apps", "list_bugs", "get_bug", "list_reports", "get_report", "get_report_statistics"
        )
        expectThat(result["tools"].items().all { it["annotations"]["readOnlyHint"].asBoolean() }).isTrue()
    }

    @Test
    fun `should only list accessible apps`() {
        val apps = callTool("list_apps")

        expectThat(apps.items().map { it["id"].asInt() }).containsExactlyInAnyOrder(accessibleApp.value)
        expectThat(apps.items().first()["reportCount"].asInt()).isEqualTo(1)
    }

    @Test
    fun `should list bugs of accessible app`() {
        val page = callTool("list_bugs", mapOf("app_id" to accessibleApp.value, "unsolved_only" to true))

        expectThat(page["total"].asInt()).isEqualTo(1)
        expectThat(page["items"].items().map { it["id"].asInt() }).containsExactlyInAnyOrder(accessibleBug.value)
    }

    @Test
    fun `should deny listing bugs of hidden app`() {
        expectToolError("list_bugs", mapOf("app_id" to hiddenApp.value))
    }

    @Test
    fun `should get accessible bug`() {
        val bug = callTool("get_bug", mapOf("bug_id" to accessibleBug.value))

        expectThat(bug["id"].asInt()).isEqualTo(accessibleBug.value)
        expectThat(bug["appId"].asInt()).isEqualTo(accessibleApp.value)
        expectThat(bug["identifiers"].size()).isEqualTo(1)
    }

    @Test
    fun `should deny getting hidden bug`() {
        expectToolError("get_bug", mapOf("bug_id" to hiddenBug.value))
    }

    @Test
    fun `should list reports of bug`() {
        val page = callTool("list_reports", mapOf("app_id" to accessibleApp.value, "bug_id" to accessibleBug.value))

        expectThat(page["total"].asInt()).isEqualTo(1)
        expectThat(page["items"].items().first()["id"].asString()).isEqualTo(accessibleReport)
    }

    @Test
    fun `should not list reports of hidden bug via accessible app`() {
        val page = callTool("list_reports", mapOf("app_id" to accessibleApp.value, "bug_id" to hiddenBug.value))

        expectThat(page["total"].asInt()).isEqualTo(0)
    }

    @Test
    fun `should get report with selected content fields`() {
        val report = callTool("get_report", mapOf("report_id" to accessibleReport, "content_fields" to listOf("LOGCAT")))

        expectThat(report["id"].asString()).isEqualTo(accessibleReport)
        expectThat(report["stacktrace"].asString().isNotBlank()).isTrue()
        expectThat(report["content"]["LOGCAT"].asString()).isEqualTo("some log")
        expectThat(report["content"].has("ANDROID_VERSION")).isFalse()
    }

    @Test
    fun `should deny getting hidden report`() {
        expectToolError("get_report", mapOf("report_id" to hiddenReport))
    }

    @Test
    fun `should return report statistics`() {
        val statistics = callTool("get_report_statistics", mapOf("app_id" to accessibleApp.value, "group_by" to "bug", "days" to 7))

        expectThat(statistics["totalReports"].asInt()).isEqualTo(1)
        expectThat(statistics["groups"].items().first()["value"].asString()).isEqualTo(accessibleBug.value.toString())
    }

    @Test
    fun `should report invalid arguments`() {
        expectToolError("list_bugs", mapOf("app_id" to accessibleApp.value, "limit" to 1000))
    }

    @Test
    fun `should respect revoked app access`() {
        withAuth(Role.ADMIN) { userRepository.setPermission(credentials.username, accessibleApp, Permission.Level.NONE) }

        expectThat(callTool("list_apps").size()).isEqualTo(0)
        expectToolError("get_report", mapOf("report_id" to accessibleReport))
    }

    @Test
    fun `should invalidate old password on regeneration`() {
        val newCredentials = withAuth(Role.ADMIN) { mcpUserService.regeneratePassword(credentials.username) }

        expectThat(post(mcpTemplate(), rpc("tools/list")).statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
        expectThat(post(TestRestTemplate().withBasicAuth(newCredentials.username, newCredentials.rawPassword), rpc("tools/list")).statusCode).isEqualTo(HttpStatus.OK)
    }

    @Test
    fun `should not regenerate password of non mcp user`() {
        val username = "user-${UUID.randomUUID()}"
        withAuth(Role.ADMIN) {
            userRepository.create(username, "password", null, Role.USER)
            assertThrows<IllegalArgumentException> { mcpUserService.regeneratePassword(username) }
        }
    }

    private fun JsonNode.items(): List<JsonNode> = (0 until size()).map { get(it) }

    private fun mcpTemplate() = TestRestTemplate().withBasicAuth(credentials.username, credentials.rawPassword)

    private fun rpc(method: String, params: Map<String, Any?>? = null) =
        listOfNotNull("jsonrpc" to "2.0", "id" to 1, "method" to method, params?.let { "params" to it }).toMap()

    private fun post(template: TestRestTemplate, body: Any): ResponseEntity<String> {
        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            accept = listOf(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
        }
        return template.exchange(url, HttpMethod.POST, HttpEntity(body, headers), String::class.java)
    }

    private fun request(body: Any): JsonNode {
        val response = post(mcpTemplate(), body)
        expectThat(response.statusCode).isEqualTo(HttpStatus.OK)
        val json = jsonMapper.readTree(response.body)
        expectThat(json.has("error")).describedAs("error: ${json["error"]}").isFalse()
        return json["result"]
    }

    private fun callToolRaw(name: String, arguments: Map<String, Any?>): JsonNode =
        request(rpc("tools/call", mapOf("name" to name, "arguments" to arguments)))

    private fun callTool(name: String, arguments: Map<String, Any?> = emptyMap()): JsonNode {
        val result = callToolRaw(name, arguments)
        expectThat(result["isError"]?.asBoolean() ?: false).describedAs("tool error: ${result["content"]}").isFalse()
        return jsonMapper.readTree(result["content"].items().first()["text"].asString())
    }

    private fun expectToolError(name: String, arguments: Map<String, Any?>) {
        expectThat(callToolRaw(name, arguments)["isError"].asBoolean()).isTrue()
    }
}
