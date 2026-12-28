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
import io.modelcontextprotocol.json.McpJsonDefaults
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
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
import strikt.assertions.all
import strikt.assertions.contains
import strikt.assertions.containsExactly
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.doesNotContain
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.convertValue
import java.util.*
import kotlin.properties.Delegates

private const val PASSWORD = "password"
private const val SENSITIVE = "sensitive@example.com"

abstract class McpIntegrationTestBase(
    private val testDataBuilder: TestDataBuilder,
    protected val userRepository: UserRepository,
    private val jsonMapper: JsonMapper,
    protected val port: Int,
) {
    protected lateinit var username: String
    protected var accessibleApp by Delegates.notNull<AppId>()
    protected var accessibleBug by Delegates.notNull<BugId>()
    protected lateinit var accessibleReport: String
    protected var hiddenApp by Delegates.notNull<AppId>()
    protected var hiddenBug by Delegates.notNull<BugId>()
    protected lateinit var hiddenReport: String

    @BeforeEach
    fun setup() {
        withAuth(Role.ADMIN) {
            accessibleApp = testDataBuilder.createApp()
            accessibleBug = testDataBuilder.createBug(accessibleApp)
            accessibleReport = testDataBuilder.createReport(accessibleApp, accessibleBug, content = """{"LOGCAT": "some log", "USER_EMAIL": "$SENSITIVE", "NOTHING": null}""")
            hiddenApp = testDataBuilder.createApp()
            hiddenBug = testDataBuilder.createBug(hiddenApp)
            hiddenReport = testDataBuilder.createReport(hiddenApp, hiddenBug)
            username = "mcp-${UUID.randomUUID()}"
            userRepository.create(username, PASSWORD, null, Role.USER, Role.API)
            userRepository.setPermission(username, accessibleApp, Permission.Level.MCP)
        }
    }

    protected fun JsonNode.items(): List<JsonNode> = (0 until size()).map { get(it) }

    protected fun mcpTemplate() = TestRestTemplate().withBasicAuth(username, PASSWORD)

    protected fun rpc(method: String, params: Map<String, Any?>? = null) =
        listOfNotNull("jsonrpc" to "2.0", "id" to 1, "method" to method, params?.let { "params" to it }).toMap()

    protected fun post(template: TestRestTemplate, body: Any): ResponseEntity<String> {
        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            accept = listOf(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
        }
        return template.exchange("http://localhost:$port/mcp", HttpMethod.POST, HttpEntity(body, headers), String::class.java)
    }

    protected fun request(body: Any): JsonNode {
        val response = post(mcpTemplate(), body)
        expectThat(response.statusCode).isEqualTo(HttpStatus.OK)
        val json = jsonMapper.readTree(response.body)
        expectThat(json.has("error")).describedAs("error: ${json["error"]}").isFalse()
        return json["result"]
    }

    protected fun listTools(): Map<String, JsonNode> = request(rpc("tools/list"))["tools"].items().associateBy { it["name"].asString() }

    protected fun callToolRaw(name: String, arguments: Map<String, Any?>): JsonNode =
        request(rpc("tools/call", mapOf("name" to name, "arguments" to arguments)))

    /**
     * Also validates the result as received by the client against the advertised output schema, as strict clients reject mismatches.
     */
    protected fun callTool(name: String, arguments: Map<String, Any?> = emptyMap()): JsonNode {
        val result = callToolRaw(name, arguments)
        expectThat(result["isError"]?.asBoolean() ?: false).describedAs("tool error: ${result["content"]}").isFalse()
        val validation = McpJsonDefaults.getSchemaValidator().validate(
            jsonMapper.convertValue<Map<String, Any>>(listTools().getValue(name)["outputSchema"]),
            jsonMapper.convertValue<Map<String, Any>>(result["structuredContent"]),
        )
        expectThat(validation.valid()).describedAs("schema violation: ${validation.errorMessage()}").isTrue()
        return result["structuredContent"]
    }

    protected fun expectToolError(name: String, arguments: Map<String, Any?>): String {
        val result = callToolRaw(name, arguments)
        expectThat(result["isError"]?.asBoolean() ?: false).describedAs("isError of $result").isTrue()
        return result["content"].items().first()["text"].asString()
    }
}

@AcrariumTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpIntegrationTest(
    @Autowired testDataBuilder: TestDataBuilder,
    @Autowired userRepository: UserRepository,
    @Autowired jsonMapper: JsonMapper,
    @LocalServerPort port: Int,
) : McpIntegrationTestBase(testDataBuilder, userRepository, jsonMapper, port) {

    @Test
    fun `should reject unauthenticated requests`() {
        val response = post(TestRestTemplate(), rpc("tools/list"))

        expectThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `should reject wrong password`() {
        val response = post(TestRestTemplate().withBasicAuth(username, "wrong"), rpc("tools/list"))

        expectThat(response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `should reject reporters`() {
        val username = "reporter-${UUID.randomUUID()}"
        withAuth(Role.ADMIN) { userRepository.create(username, "password", null, Role.REPORTER) }

        val response = post(TestRestTemplate().withBasicAuth(username, "password"), rpc("tools/list"))

        expectThat(response.statusCode).isEqualTo(HttpStatus.FORBIDDEN)
    }

    @Test
    fun `mcp permission should not grant access via rest api`() {
        fun get(path: String) = mcpTemplate().getForEntity("http://localhost:$port/api/$path", String::class.java)

        expectThat(get("apps").body).isEqualTo("[]")
        for (path in listOf("apps/$accessibleApp", "apps/$accessibleApp/bugs", "bugs/$accessibleBug", "apps/$accessibleApp/reports", "reports/$accessibleReport")) {
            expectThat(get(path).statusCode).describedAs(path).isEqualTo(HttpStatus.FORBIDDEN)
        }
    }

    @ParameterizedTest
    @EnumSource(Permission.Level::class, names = ["NONE"], mode = EnumSource.Mode.EXCLUDE)
    fun `should grant access with mcp permission or higher`(level: Permission.Level) {
        withAuth(Role.ADMIN) { userRepository.setPermission(username, accessibleApp, level) }

        expectThat(callTool("get_report", mapOf("reportId" to accessibleReport))["id"].asString()).isEqualTo(accessibleReport)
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
        expectThat(result["instructions"].asString()).contains("list_apps")
        expectThat(result["capabilities"].propertyNames().filter { it != "logging" }).containsExactly("tools")
    }

    @Test
    fun `should list tools`() {
        val tools = listTools()

        expectThat(tools.keys).containsExactlyInAnyOrder("list_apps", "list_bugs", "get_bug", "list_reports", "get_report", "get_report_statistics")
        expectThat(tools.values).all {
            get { this["annotations"]["readOnlyHint"].asBoolean() }.isTrue()
            get { this["outputSchema"]["type"].asString() }.isEqualTo("object")
        }
        expectThat(tools.getValue("list_bugs")["inputSchema"]) {
            get { this["required"].items().map { it.asString() } }.containsExactly("appId")
            get { this["properties"]["sort"]["enum"].items().map { it.asString() } }.contains("REPORT_COUNT")
        }
    }

    @Test
    fun `should only list accessible apps`() {
        val apps = callTool("list_apps")["apps"]

        expectThat(apps.items().map { it["id"].asInt() }).containsExactlyInAnyOrder(accessibleApp.value)
        expectThat(apps.items().first()["reportCount"].asInt()).isEqualTo(1)
    }

    @Test
    fun `should list bugs of accessible app`() {
        val page = callTool("list_bugs", mapOf("appId" to accessibleApp.value, "unsolvedOnly" to true, "sort" to "REPORT_COUNT"))

        expectThat(page["total"].asInt()).isEqualTo(1)
        expectThat(page["items"].items().map { it["id"].asInt() }).containsExactlyInAnyOrder(accessibleBug.value)
    }

    @Test
    fun `should deny listing bugs of hidden app`() {
        expectToolError("list_bugs", mapOf("appId" to hiddenApp.value))
    }

    @Test
    fun `should get accessible bug`() {
        val bug = callTool("get_bug", mapOf("bugId" to accessibleBug.value))

        expectThat(bug["id"].asInt()).isEqualTo(accessibleBug.value)
        expectThat(bug["appId"].asInt()).isEqualTo(accessibleApp.value)
        expectThat(bug["identifiers"].size()).isEqualTo(1)
    }

    @Test
    fun `should deny getting hidden bug`() {
        expectThat(expectToolError("get_bug", mapOf("bugId" to hiddenBug.value))).isEqualTo(expectToolError("get_bug", mapOf("bugId" to Int.MAX_VALUE)))
    }

    @Test
    fun `should list reports of bug`() {
        val page = callTool("list_reports", mapOf("appId" to accessibleApp.value, "bugId" to accessibleBug.value))

        expectThat(page["total"].asInt()).isEqualTo(1)
        expectThat(page["items"].items().first()["id"].asString()).isEqualTo(accessibleReport)
    }

    @Test
    fun `should not list reports of hidden bug via accessible app`() {
        val page = callTool("list_reports", mapOf("appId" to accessibleApp.value, "bugId" to hiddenBug.value))

        expectThat(page["total"].asInt()).isEqualTo(0)
    }

    @Test
    fun `should get report without sensitive content`() {
        val report = callTool("get_report", mapOf("reportId" to accessibleReport))

        expectThat(report["id"].asString()).isEqualTo(accessibleReport)
        expectThat(report["stacktrace"].asString().isNotBlank()).isTrue()
        expectThat(report.toString()) {
            not().contains(SENSITIVE)
            not().contains("some log")
        }
        expectThat(report.propertyNames()) {
            doesNotContain("content", "userEmail", "userComment")
        }
    }

    @Test
    fun `should not provide raw report content by default`() {
        expectThat(expectToolError("get_report_content", mapOf("reportId" to accessibleReport))).not().contains(SENSITIVE)
    }

    @Test
    fun `should deny getting hidden report`() {
        expectToolError("get_report", mapOf("reportId" to hiddenReport))
    }

    @Test
    fun `should return report statistics`() {
        val statistics = callTool("get_report_statistics", mapOf("appId" to accessibleApp.value, "groupBy" to "BUG", "days" to 7))

        expectThat(statistics["totalReports"].asInt()).isEqualTo(1)
        expectThat(statistics["groups"].items().first()["value"].asString()).isEqualTo(accessibleBug.value.toString())
    }

    @Test
    fun `should report invalid arguments`() {
        expectThat(expectToolError("list_bugs", mapOf("appId" to accessibleApp.value, "limit" to 1000))).contains("'limit' must be between")
        expectToolError("list_bugs", emptyMap())
        expectToolError("list_bugs", mapOf("appId" to accessibleApp.value, "sort" to "UNKNOWN"))
    }

    @Test
    fun `should respect revoked app access`() {
        withAuth(Role.ADMIN) { userRepository.setPermission(username, accessibleApp, Permission.Level.NONE) }

        expectThat(callTool("list_apps")["apps"].size()).isEqualTo(0)
        expectToolError("get_report", mapOf("reportId" to accessibleReport))
    }
}

@AcrariumTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpReportContentIntegrationTest(
    @Autowired testDataBuilder: TestDataBuilder,
    @Autowired userRepository: UserRepository,
    @Autowired jsonMapper: JsonMapper,
    @LocalServerPort port: Int,
) : McpIntegrationTestBase(testDataBuilder, userRepository, jsonMapper, port) {
    @BeforeEach
    fun enableReportContent() = setReportContentEnabled(true)

    private fun setReportContentEnabled(enabled: Boolean) = withAuth(Role.ADMIN) { userRepository.setRole(username, Role.MCP_REPORT_CONTENT, enabled) }

    @ParameterizedTest
    @EnumSource(Permission.Level::class, names = ["NONE"], mode = EnumSource.Mode.EXCLUDE)
    fun `should only be available if enabled for the user`(level: Permission.Level) {
        withAuth(Role.ADMIN) { userRepository.setPermission(username, accessibleApp, level) }
        expectThat(listTools().keys).contains("get_report_content")
        expectThat(callTool("get_report_content", mapOf("reportId" to accessibleReport)).toString()).contains(SENSITIVE)

        setReportContentEnabled(false)

        expectThat(listTools().keys).doesNotContain("get_report_content")
        expectThat(expectToolError("get_report_content", mapOf("reportId" to accessibleReport))).not().contains(SENSITIVE)
    }

    @Test
    fun `should not be available for apps without permission`() {
        expectThat(expectToolError("get_report_content", mapOf("reportId" to hiddenReport))).not().contains(SENSITIVE)
    }

    @Test
    fun `should return raw content`() {
        val result = callTool("get_report_content", mapOf("reportId" to accessibleReport))

        expectThat(result["content"]["LOGCAT"].asString()).isEqualTo("some log")
        expectThat(result["content"]["USER_EMAIL"].asString()).isEqualTo(SENSITIVE)
    }

    @Test
    fun `should only return selected fields`() {
        val result = callTool("get_report_content", mapOf("reportId" to accessibleReport, "fields" to listOf("LOGCAT")))

        expectThat(result["content"].propertyNames()).containsExactly("LOGCAT")
    }

    @Test
    fun `should deny content of hidden report`() {
        expectToolError("get_report_content", mapOf("reportId" to hiddenReport))
    }
}
