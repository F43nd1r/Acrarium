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

import com.faendir.acra.dataprovider.AcrariumSort
import com.faendir.acra.jooq.generated.tables.references.REPORT
import com.faendir.acra.persistence.app.AppId
import com.faendir.acra.persistence.app.AppRepository
import com.faendir.acra.persistence.app.AppStats
import com.faendir.acra.persistence.bug.BugId
import com.faendir.acra.persistence.bug.BugIdentifier
import com.faendir.acra.persistence.bug.BugRepository
import com.faendir.acra.persistence.bug.BugStats
import com.faendir.acra.persistence.report.ReportRepository
import com.faendir.acra.persistence.report.ReportRow
import com.faendir.acra.persistence.version.VersionKey
import com.faendir.acra.persistence.version.VersionRepository
import com.faendir.acra.persistence.version.toVersionKey
import com.faendir.acra.util.retrace
import com.fasterxml.jackson.annotation.JsonRawValue
import com.vaadin.flow.data.provider.SortDirection
import io.github.oshai.kotlinlogging.KotlinLogging
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest
import io.modelcontextprotocol.spec.McpSchema.CallToolResult
import io.modelcontextprotocol.spec.McpSchema.Tool
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations
import org.jooq.Field
import org.jooq.impl.DSL
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.Instant
import java.time.temporal.ChronoUnit

private val logger = KotlinLogging.logger {}

/**
 * Read-only MCP tools giving agents access to apps, bugs and reports.
 *
 * All data access goes through the regular repositories, so the method security of the repositories
 * restricts MCP users to the apps they were granted access to.
 */
@Component
class McpTools(
    private val appRepository: AppRepository,
    private val bugRepository: BugRepository,
    private val reportRepository: ReportRepository,
    private val versionRepository: VersionRepository,
    private val jsonMapper: JsonMapper,
) {
    fun specifications(): List<SyncToolSpecification> = listOf(
        tool(
            name = "list_apps",
            title = "List apps",
            description = "Lists all apps you have access to, including their report count, total bug count and unsolved bug count. " +
                    "Use the returned app ids for the other tools.",
            inputSchema = objectSchema(),
        ) { listApps() },
        tool(
            name = "list_bugs",
            title = "List bugs",
            description = "Lists the bugs of an app. A bug groups all crash reports with the same exception and crash location. " +
                    "Results are paginated, check 'total' to see whether there are more.",
            inputSchema = objectSchema(
                "app_id" to integerProperty("Id of the app, as returned by list_apps"),
                "unsolved_only" to booleanProperty("Only return bugs which are not marked as solved, or which reappeared in a newer version (regressions). Defaults to false."),
                "title_contains" to stringProperty("Only return bugs whose title contains this text"),
                "sort" to enumProperty(
                    "Sort order. 'title' is ascending, all others are descending. Defaults to 'latest_report'.",
                    BugSort.entries.map { it.key },
                ),
                *paginationProperties(),
                required = listOf("app_id"),
            ),
        ) { listBugs(it) },
        tool(
            name = "get_bug",
            title = "Get bug",
            description = "Returns the details of a bug, including the identifiers (exception class, message, crash line and cause) used to group reports into this bug. " +
                    "Use list_reports with bug_id to find the individual reports.",
            inputSchema = objectSchema(
                "bug_id" to integerProperty("Id of the bug, as returned by list_bugs"),
                required = listOf("bug_id"),
            ),
        ) { getBug(it) },
        tool(
            name = "list_reports",
            title = "List reports",
            description = "Lists crash reports of an app, newest first. Optionally restricted to a single bug or installation. " +
                    "Results are paginated, check 'total' to see whether there are more. Use get_report to get the full report.",
            inputSchema = objectSchema(
                "app_id" to integerProperty("Id of the app, as returned by list_apps"),
                "bug_id" to integerProperty("Only return reports of this bug"),
                "installation_id" to stringProperty("Only return reports from installations whose id contains this text"),
                "exception_class" to stringProperty("Only return reports whose exception class contains this text"),
                "exclude_silent" to booleanProperty("Exclude reports which were sent silently (i.e. which did not crash the app). Defaults to false."),
                *paginationProperties(),
                required = listOf("app_id"),
            ),
        ) { listReports(it) },
        tool(
            name = "get_report",
            title = "Get report",
            description = "Returns a single crash report including its stacktrace. If a ProGuard/R8 mapping was uploaded for the app version, " +
                    "the stacktrace is de-obfuscated. By default the complete raw ACRA report content (device info, logcat, custom data, ...) is included, " +
                    "which can be large: use content_fields to only return selected top-level fields of it.",
            inputSchema = objectSchema(
                "report_id" to stringProperty("Id of the report, as returned by list_reports"),
                "include_content" to booleanProperty("Include the raw ACRA report content. Defaults to true."),
                "content_fields" to stringArrayProperty("Only include these top-level fields of the raw ACRA report content, e.g. [\"LOGCAT\", \"CUSTOM_DATA\", \"BUILD_CONFIG\"]."),
                "retrace" to booleanProperty("De-obfuscate the stacktrace if a mapping is available. Defaults to true."),
                required = listOf("report_id"),
            ),
        ) { getReport(it) },
        tool(
            name = "get_report_statistics",
            title = "Get report statistics",
            description = "Counts the reports of an app (or a single bug) grouped by an attribute, e.g. to find out which Android versions, devices or app versions are affected, " +
                    "or how the number of reports developed over time.",
            inputSchema = objectSchema(
                "app_id" to integerProperty("Id of the app, as returned by list_apps"),
                "group_by" to enumProperty("Attribute to group the reports by. 'day' groups by the UTC date of the report.", StatisticsGroup.entries.map { it.key }),
                "bug_id" to integerProperty("Only count reports of this bug"),
                "days" to integerProperty("Only count reports of the last n days", minimum = 1),
                required = listOf("app_id", "group_by"),
            ),
        ) { getReportStatistics(it) },
    )

    private fun listApps(): List<AppStats> =
        appRepository.getProvider()
            .fetch(emptySet(), listOf(AcrariumSort(AppStats.Sort.NAME, SortDirection.ASCENDING)), 0, Int.MAX_VALUE)
            .toList()

    private fun listBugs(args: Arguments): Page<BugSummaryDto> {
        val appId = AppId(args.requireInt("app_id"))
        val (offset, limit) = args.pagination()
        val filters = buildSet<BugStats.Filter> {
            if (args.boolean("unsolved_only") == true) add(BugStats.Filter.IS_NOT_SOLVED_OR_REGRESSION)
            args.string("title_contains")?.let { add(BugStats.Filter.TITLE(it)) }
        }
        val sort = args.enum<BugSort>("sort") ?: BugSort.LATEST_REPORT
        val provider = bugRepository.getProvider(appId)
        val versionNames = versionNames(appId)
        return Page(
            total = provider.size(filters),
            offset = offset,
            items = provider.fetch(filters, listOf(AcrariumSort(sort.sort, sort.direction)), offset, limit)
                .map {
                    BugSummaryDto(
                        id = it.id.value,
                        title = it.title,
                        reportCount = it.reportCount,
                        affectedInstallations = it.affectedInstallations,
                        latestReport = it.latestReport.toString(),
                        latestVersion = it.latestVersionKey.toDto(versionNames),
                        solvedVersion = it.solvedVersionKey?.toDto(versionNames),
                    )
                }
                .toList(),
        )
    }

    private fun getBug(args: Arguments): BugDto {
        val bugId = BugId(args.requireInt("bug_id"))
        val bug = bugRepository.find(bugId) ?: throw AccessDeniedException(NOT_FOUND_OR_DENIED_MESSAGE)
        val versionNames = versionNames(bug.appId)
        return BugDto(
            id = bug.id.value,
            appId = bug.appId.value,
            appName = appRepository.findName(bug.appId),
            title = bug.title,
            reportCount = bug.reportCount,
            affectedInstallations = bug.affectedInstallations,
            latestReport = bug.latestReport?.toString(),
            latestVersion = bug.latestVersionKey.toDto(versionNames),
            solvedVersion = bug.solvedVersionKey?.toDto(versionNames),
            identifiers = bugRepository.getIdentifiers(bug.id),
        )
    }

    private fun listReports(args: Arguments): Page<ReportSummaryDto> {
        val appId = AppId(args.requireInt("app_id"))
        val (offset, limit) = args.pagination()
        val filters = buildSet<ReportRow.Filter> {
            // the app filter of the provider ensures that only reports of the given app are returned, even for a bug of another app
            args.int("bug_id")?.let { add(ReportRow.Filter.BUG(BugId(it))) }
            args.string("installation_id")?.let { add(ReportRow.Filter.INSTALLATION_ID(it)) }
            args.string("exception_class")?.let { add(ReportRow.Filter.EXCEPTION_CLASS(it)) }
            if (args.boolean("exclude_silent") == true) add(ReportRow.Filter.IS_NOT_SILENT)
        }
        val provider = reportRepository.getProvider(appId, emptyList())
        return Page(
            total = provider.size(filters),
            offset = offset,
            items = provider.fetch(filters, listOf(AcrariumSort(ReportRow.Sort.DATE, SortDirection.DESCENDING)), offset, limit)
                .map {
                    ReportSummaryDto(
                        id = it.id,
                        date = it.date.toString(),
                        bugId = it.bugId.value,
                        versionCode = it.versionCode,
                        versionFlavor = it.versionFlavor,
                        androidVersion = it.androidVersion,
                        marketingDevice = it.marketingDevice,
                        phoneModel = it.phoneModel,
                        installationId = it.installationId,
                        isSilent = it.isSilent,
                        exceptionClass = it.exceptionClass,
                        message = it.message,
                    )
                }
                .toList(),
        )
    }

    private fun getReport(args: Arguments): ReportDto {
        val report = reportRepository.find(args.requireString("report_id")) ?: throw AccessDeniedException(NOT_FOUND_OR_DENIED_MESSAGE)
        val mappings = if (args.boolean("retrace") != false) versionRepository.find(report.appId, report.versionCode, report.versionFlavor)?.mappings else null
        val content = if (args.boolean("include_content") != false) {
            // only parse the (potentially large) content if fields have to be filtered
            val fields = args.stringList("content_fields")
            if (fields != null) jsonMapper.writeValueAsString((jsonMapper.readTree(report.content.data()) as ObjectNode).retain(fields)) else report.content.data()
        } else null
        return ReportDto(
            id = report.id,
            appId = report.appId.value,
            bugId = report.bugId.value,
            date = report.date.toString(),
            versionCode = report.versionCode,
            versionFlavor = report.versionFlavor,
            androidVersion = report.androidVersion,
            brand = report.brand,
            phoneModel = report.phoneModel,
            device = report.device,
            marketingDevice = report.marketingDevice,
            installationId = report.installationId,
            isSilent = report.isSilent,
            userComment = report.userComment,
            userEmail = report.userEmail,
            exceptionClass = report.exceptionClass,
            message = report.message,
            crashLine = report.crashLine,
            cause = report.cause,
            stacktrace = mappings?.let { report.stacktrace.retrace(it) } ?: report.stacktrace,
            isStacktraceRetraced = mappings != null,
            attachments = reportRepository.findAttachmentNames(report.id),
            content = content,
        )
    }

    private fun getReportStatistics(args: Arguments): ReportStatisticsDto {
        val appId = AppId(args.requireInt("app_id"))
        val group = args.requireEnum<StatisticsGroup>("group_by")
        val conditions = listOfNotNull(
            args.int("bug_id")?.let { REPORT.BUG_ID.eq(BugId(it)) },
            args.int("days")?.let {
                require(it > 0) { "'days' must be positive" }
                REPORT.DATE.greaterOrEqual(Instant.now().minus(it.toLong(), ChronoUnit.DAYS))
            },
        )
        val counts = reportRepository.countGroupedBy(appId, group.field, DSL.and(conditions))
            .map { (value, count) -> GroupCountDto(value?.toString(), count) }
            .let { if (group == StatisticsGroup.DAY) it.sortedBy { c -> c.value } else it.sortedByDescending { c -> c.count } }
        return ReportStatisticsDto(
            groupBy = group.key,
            totalReports = counts.sumOf { it.count },
            groups = counts.take(MAX_STATISTICS_GROUPS),
            truncated = counts.size > MAX_STATISTICS_GROUPS,
        )
    }

    private fun versionNames(appId: AppId): Map<VersionKey, String> = versionRepository.getVersionNames(appId).associate { it.toVersionKey() to it.name }

    private fun VersionKey.toDto(names: Map<VersionKey, String>) = VersionDto(code, flavor, names[this])

    private fun tool(name: String, title: String, description: String, inputSchema: Map<String, Any>, handler: (Arguments) -> Any): SyncToolSpecification =
        SyncToolSpecification.builder()
            .tool(
                Tool.builder()
                    .name(name)
                    .title(title)
                    .description(description)
                    .inputSchema(inputSchema)
                    .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false).idempotentHint(true).openWorldHint(false).build())
                    .build()
            )
            .callHandler { _, request -> call(name, request, handler) }
            .build()

    /**
     * Tools are executed on the request thread (see [McpServerConfiguration]), so repository method security applies to the authenticated MCP user.
     */
    private fun call(name: String, request: CallToolRequest, handler: (Arguments) -> Any): CallToolResult = try {
        CallToolResult.builder().addTextContent(jsonMapper.writeValueAsString(handler(Arguments(request.arguments().orEmpty())))).isError(false).build()
    } catch (_: AccessDeniedException) {
        errorResult(NOT_FOUND_OR_DENIED_MESSAGE)
    } catch (e: IllegalArgumentException) {
        errorResult(e.message ?: "Invalid arguments")
    } catch (e: Exception) {
        logger.error(e) { "MCP tool $name failed" }
        errorResult("Internal error while executing $name")
    }

    private fun errorResult(message: String): CallToolResult = CallToolResult.builder().addTextContent(message).isError(true).build()

    private enum class BugSort(val sort: BugStats.Sort, val direction: SortDirection = SortDirection.DESCENDING) {
        LATEST_REPORT(BugStats.Sort.LATEST_REPORT),
        REPORT_COUNT(BugStats.Sort.REPORT_COUNT),
        AFFECTED_INSTALLATIONS(BugStats.Sort.AFFECTED_INSTALLATIONS),
        LATEST_VERSION(BugStats.Sort.LATEST_VERSION_CODE),
        TITLE(BugStats.Sort.TITLE, SortDirection.ASCENDING),
    }

    private enum class StatisticsGroup(val field: Field<*>) {
        ANDROID_VERSION(REPORT.ANDROID_VERSION),
        APP_VERSION(REPORT.VERSION_CODE),
        DEVICE(REPORT.MARKETING_DEVICE),
        PHONE_MODEL(REPORT.PHONE_MODEL),
        BRAND(REPORT.BRAND),
        EXCEPTION_CLASS(REPORT.EXCEPTION_CLASS),
        BUG(REPORT.BUG_ID),
        DAY(DSL.field("DATE({0})", String::class.java, REPORT.DATE)),
    }

    companion object {
        const val DEFAULT_LIMIT = 25
        const val MAX_LIMIT = 100
        const val MAX_STATISTICS_GROUPS = 100
        const val NOT_FOUND_OR_DENIED_MESSAGE = "The requested resource does not exist or you do not have permission to access it."
    }
}

/**
 * Type-safe access to the (untyped) arguments of a tool call.
 */
internal class Arguments(private val map: Map<String, Any?>) {
    fun int(name: String): Int? {
        val value = map[name] ?: return null
        return when (value) {
            is Number -> value.toDouble().takeIf { it % 1.0 == 0.0 && it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }?.toInt()
            is String -> value.toIntOrNull()
            else -> null
        } ?: throw IllegalArgumentException("Argument '$name' must be an integer")
    }

    fun requireInt(name: String): Int = int(name) ?: throw IllegalArgumentException("Missing required argument '$name'")

    /**
     * @return the argument as string, or null if it is missing or blank
     */
    fun string(name: String): String? = when (val value = map[name]) {
        null -> null
        is String -> value
        is Number, is Boolean -> value.toString()
        else -> throw IllegalArgumentException("Argument '$name' must be a string")
    }?.takeIf { it.isNotBlank() }

    fun requireString(name: String): String = string(name) ?: throw IllegalArgumentException("Missing required argument '$name'")

    fun boolean(name: String): Boolean? = when (val value = map[name]) {
        null -> null
        is Boolean -> value
        is String -> value.toBooleanStrictOrNull() ?: throw IllegalArgumentException("Argument '$name' must be a boolean")
        else -> throw IllegalArgumentException("Argument '$name' must be a boolean")
    }

    fun stringList(name: String): List<String>? = when (val value = map[name]) {
        null -> null
        is Collection<*> -> value.map { it?.toString() ?: throw IllegalArgumentException("Argument '$name' must not contain null") }
        is String -> listOf(value)
        else -> throw IllegalArgumentException("Argument '$name' must be an array of strings")
    }

    inline fun <reified E : Enum<E>> enum(name: String): E? = string(name)?.let { value ->
        enumValues<E>().find { it.key == value } ?: throw IllegalArgumentException("Argument '$name' must be one of ${enumValues<E>().joinToString { it.key }}")
    }

    inline fun <reified E : Enum<E>> requireEnum(name: String): E = enum<E>(name) ?: throw IllegalArgumentException("Missing required argument '$name'")

    fun pagination(): Pair<Int, Int> {
        val offset = int("offset") ?: 0
        val limit = int("limit") ?: McpTools.DEFAULT_LIMIT
        require(offset >= 0) { "'offset' must not be negative" }
        require(limit in 1..McpTools.MAX_LIMIT) { "'limit' must be between 1 and ${McpTools.MAX_LIMIT}" }
        return offset to limit
    }
}

/**
 * Name of an enum entry as used in tool arguments, e.g. LATEST_REPORT -> latest_report
 */
internal val Enum<*>.key: String get() = name.lowercase()

private fun objectSchema(vararg properties: Pair<String, Map<String, Any>>, required: List<String> = emptyList()): Map<String, Any> =
    mapOf("type" to "object", "properties" to mapOf(*properties), "required" to required)

private fun integerProperty(description: String, minimum: Int? = null, maximum: Int? = null): Map<String, Any> =
    listOfNotNull("type" to "integer", "description" to description, minimum?.let { "minimum" to it }, maximum?.let { "maximum" to it }).toMap()

private fun stringProperty(description: String): Map<String, Any> = mapOf("type" to "string", "description" to description)

private fun booleanProperty(description: String): Map<String, Any> = mapOf("type" to "boolean", "description" to description)

private fun enumProperty(description: String, values: List<String>): Map<String, Any> = mapOf("type" to "string", "description" to description, "enum" to values)

private fun stringArrayProperty(description: String): Map<String, Any> = mapOf("type" to "array", "description" to description, "items" to mapOf("type" to "string"))

private fun paginationProperties() = arrayOf(
    "limit" to integerProperty("Maximum number of results. Defaults to ${McpTools.DEFAULT_LIMIT}.", minimum = 1, maximum = McpTools.MAX_LIMIT),
    "offset" to integerProperty("Number of results to skip, for pagination. Defaults to 0.", minimum = 0),
)

data class Page<T>(val total: Int, val offset: Int, val items: List<T>)

data class VersionDto(val code: Int, val flavor: String, val name: String?)

data class BugSummaryDto(
    val id: Int,
    val title: String,
    val reportCount: Int,
    val affectedInstallations: Int,
    val latestReport: String,
    val latestVersion: VersionDto,
    val solvedVersion: VersionDto?,
)

data class BugDto(
    val id: Int,
    val appId: Int,
    val appName: String?,
    val title: String,
    val reportCount: Int,
    val affectedInstallations: Int,
    val latestReport: String?,
    val latestVersion: VersionDto,
    val solvedVersion: VersionDto?,
    val identifiers: List<BugIdentifier>,
)

data class ReportSummaryDto(
    val id: String,
    val date: String,
    val bugId: Int,
    val versionCode: Int,
    val versionFlavor: String,
    val androidVersion: String?,
    val marketingDevice: String,
    val phoneModel: String?,
    val installationId: String,
    val isSilent: Boolean,
    val exceptionClass: String,
    val message: String?,
)

data class ReportDto(
    val id: String,
    val appId: Int,
    val bugId: Int,
    val date: String,
    val versionCode: Int,
    val versionFlavor: String,
    val androidVersion: String?,
    val brand: String?,
    val phoneModel: String?,
    val device: String,
    val marketingDevice: String,
    val installationId: String,
    val isSilent: Boolean,
    val userComment: String?,
    val userEmail: String?,
    val exceptionClass: String,
    val message: String?,
    val crashLine: String?,
    val cause: String?,
    val stacktrace: String,
    val isStacktraceRetraced: Boolean,
    val attachments: List<String>,
    @get:JsonRawValue
    val content: String?,
)

data class GroupCountDto(val value: String?, val count: Int)

data class ReportStatisticsDto(val groupBy: String, val totalReports: Int, val groups: List<GroupCountDto>, val truncated: Boolean)
