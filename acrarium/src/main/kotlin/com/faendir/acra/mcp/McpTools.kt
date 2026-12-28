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
import com.faendir.acra.persistence.bug.BugRepository
import com.faendir.acra.persistence.bug.BugStats
import com.faendir.acra.persistence.report.ReportRepository
import com.faendir.acra.persistence.report.ReportRow
import com.faendir.acra.persistence.version.VersionKey
import com.faendir.acra.persistence.version.VersionRepository
import com.faendir.acra.persistence.version.toVersionKey
import com.faendir.acra.util.retrace
import com.vaadin.flow.data.provider.SortDirection
import org.jooq.Field
import org.jooq.impl.DSL
import org.springframework.ai.mcp.annotation.McpTool
import org.springframework.ai.mcp.annotation.McpToolParam
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val DEFAULT_LIMIT = 25
private const val MAX_LIMIT = 100
private const val MAX_STATISTICS_GROUPS = 100
private const val APP_ID_DESCRIPTION = "Id of the app, as returned by list_apps"
private const val LIMIT_DESCRIPTION = "Maximum number of results, between 1 and $MAX_LIMIT. Defaults to $DEFAULT_LIMIT."
private const val OFFSET_DESCRIPTION = "Number of results to skip, for pagination. Defaults to 0."

/**
 * Read-only MCP tools giving agents access to apps, bugs and reports.
 *
 * Tools run on the request thread and all data access goes through the regular repositories,
 * so repository method security restricts agents to the apps their user has access to.
 */
@Component
@PreAuthorize("isUser()")
class McpTools(
    private val appRepository: AppRepository,
    private val bugRepository: BugRepository,
    private val reportRepository: ReportRepository,
    private val versionRepository: VersionRepository,
) {
    @McpTool(
        name = "list_apps",
        title = "List apps",
        description = "Lists all apps you have access to, including their report count, total bug count and unsolved bug count. " +
                "Use the returned app ids for the other tools.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun listApps(): AppList = AppList(
        appRepository.getProvider()
            .fetch(emptySet(), listOf(AcrariumSort(AppStats.Sort.NAME, SortDirection.ASCENDING)), 0, Int.MAX_VALUE)
            .map { AppSummary(it.id.value, it.name, it.reportCount, it.totalBugCount, it.unsolvedBugCount) }
            .toList()
    )

    @McpTool(
        name = "list_bugs",
        title = "List bugs",
        description = "Lists the bugs of an app. A bug groups all crash reports with the same exception and crash location. " +
                "Results are paginated, check 'total' to see whether there are more.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun listBugs(
        @McpToolParam(description = APP_ID_DESCRIPTION)
        appId: Int,
        @McpToolParam(
            description = "Only return bugs which are not marked as solved, or which reappeared in a newer version (regressions). Defaults to false.",
            required = false
        )
        unsolvedOnly: Boolean?,
        @McpToolParam(description = "Only return bugs whose title contains this text", required = false)
        titleContains: String?,
        @McpToolParam(description = "Sort order. TITLE is ascending, all others are descending. Defaults to LATEST_REPORT.", required = false)
        sort: BugSort?,
        @McpToolParam(description = LIMIT_DESCRIPTION, required = false)
        limit: Int?,
        @McpToolParam(description = OFFSET_DESCRIPTION, required = false)
        offset: Int?,
    ): Page<BugSummary> {
        val filters = buildSet {
            if (unsolvedOnly == true) add(BugStats.Filter.IS_NOT_SOLVED_OR_REGRESSION)
            if (!titleContains.isNullOrBlank()) add(BugStats.Filter.TITLE(titleContains))
        }
        val provider = bugRepository.getProvider(AppId(appId))
        val versionNames = getVersionNames(AppId(appId))
        val (sortField, sortDirection) = (sort ?: BugSort.LATEST_REPORT).let { it.field to it.direction }
        return page(limit, offset, provider.size(filters)) { checkedLimit, checkedOffset ->
            provider.fetch(filters, listOf(AcrariumSort(sortField, sortDirection)), checkedOffset, checkedLimit)
                .map {
                    BugSummary(
                        id = it.id.value,
                        title = it.title,
                        reportCount = it.reportCount,
                        affectedInstallations = it.affectedInstallations,
                        latestReport = it.latestReport.toString(),
                        latestVersion = it.latestVersionKey.toAppVersion(versionNames),
                        solvedVersion = it.solvedVersionKey?.toAppVersion(versionNames),
                    )
                }
                .toList()
        }
    }

    @McpTool(
        name = "get_bug",
        title = "Get bug",
        description = "Returns the details of a bug, including the identifiers (exception class, message, crash line and cause) used to group reports into this bug. " +
                "Use list_reports with bugId to find the individual reports.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun getBug(
        @McpToolParam(description = "Id of the bug, as returned by list_bugs")
        bugId: Int
    ): BugDetails {
        val bug = bugRepository.find(BugId(bugId)) ?: throw notFoundOrDenied()
        val versionNames = getVersionNames(bug.appId)
        return BugDetails(
            id = bug.id.value,
            appId = bug.appId.value,
            title = bug.title,
            reportCount = bug.reportCount,
            affectedInstallations = bug.affectedInstallations,
            latestReport = bug.latestReport?.toString(),
            latestVersion = bug.latestVersionKey.toAppVersion(versionNames),
            solvedVersion = bug.solvedVersionKey?.toAppVersion(versionNames),
            identifiers = bugRepository.getIdentifiers(bug.id).map { BugIdentifierDetails(it.exceptionClass, it.message, it.crashLine, it.cause) },
        )
    }

    @McpTool(
        name = "list_reports",
        title = "List reports",
        description = "Lists crash reports of an app, newest first. Optionally restricted to a single bug or installation. " +
                "Results are paginated, check 'total' to see whether there are more. Use get_report to get the stacktrace.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun listReports(
        @McpToolParam(description = APP_ID_DESCRIPTION)
        appId: Int,
        @McpToolParam(description = "Only return reports of this bug", required = false)
        bugId: Int?,
        @McpToolParam(description = "Only return reports from installations whose id contains this text", required = false)
        installationId: String?,
        @McpToolParam(description = "Only return reports whose exception class contains this text", required = false)
        exceptionClass: String?,
        @McpToolParam(description = "Exclude reports which were sent silently (i.e. which did not crash the app). Defaults to false.", required = false)
        excludeSilent: Boolean?,
        @McpToolParam(description = LIMIT_DESCRIPTION, required = false)
        limit: Int?,
        @McpToolParam(description = OFFSET_DESCRIPTION, required = false)
        offset: Int?,
    ): Page<ReportSummary> {
        val filters = buildSet {
            // the provider only returns reports of the given app, even if the bug belongs to another app
            if (bugId != null) add(ReportRow.Filter.BUG(BugId(bugId)))
            if (!installationId.isNullOrBlank()) add(ReportRow.Filter.INSTALLATION_ID(installationId))
            if (!exceptionClass.isNullOrBlank()) add(ReportRow.Filter.EXCEPTION_CLASS(exceptionClass))
            if (excludeSilent == true) add(ReportRow.Filter.IS_NOT_SILENT)
        }
        val provider = reportRepository.getProvider(AppId(appId), emptyList())
        return page(limit, offset, provider.size(filters)) { checkedLimit, checkedOffset ->
            provider.fetch(filters, listOf(AcrariumSort(ReportRow.Sort.DATE, SortDirection.DESCENDING)), checkedOffset, checkedLimit)
                .map {
                    ReportSummary(
                        id = it.id,
                        bugId = it.bugId.value,
                        date = it.date.toString(),
                        versionCode = it.versionCode,
                        versionFlavor = it.versionFlavor,
                        androidVersion = it.androidVersion,
                        phoneModel = it.phoneModel,
                        marketingDevice = it.marketingDevice,
                        installationId = it.installationId,
                        silent = it.isSilent,
                        exceptionClass = it.exceptionClass,
                        message = it.message,
                    )
                }
                .toList()
        }
    }

    @McpTool(
        name = "get_report",
        title = "Get report",
        description = "Returns a single crash report including its stacktrace, which is de-obfuscated if a ProGuard/R8 mapping was uploaded for the app version.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun getReport(
        @McpToolParam(description = "Id of the report, as returned by list_reports")
        reportId: String
    ): ReportDetails {
        val report = reportRepository.find(reportId) ?: throw notFoundOrDenied()
        val mappings = versionRepository.find(report.appId, report.versionCode, report.versionFlavor)?.mappings
        return ReportDetails(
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
            silent = report.isSilent,
            exceptionClass = report.exceptionClass,
            message = report.message,
            crashLine = report.crashLine,
            cause = report.cause,
            stacktrace = mappings?.let { report.stacktrace.retrace(it) } ?: report.stacktrace,
            stacktraceDeobfuscated = mappings != null,
            attachments = reportRepository.findAttachmentNames(report.id),
        )
    }

    @McpTool(
        name = "get_report_statistics",
        title = "Get report statistics",
        description = "Counts the reports of an app (or a single bug) grouped by an attribute, e.g. to find out which Android versions, devices or app versions are affected, " +
                "or how the number of reports developed over time.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun getReportStatistics(
        @McpToolParam(description = APP_ID_DESCRIPTION)
        appId: Int,
        @McpToolParam(description = "Attribute to group the reports by. DAY groups by the UTC date of the report.")
        groupBy: StatisticsGroup,
        @McpToolParam(description = "Only count reports of this bug", required = false)
        bugId: Int?,
        @McpToolParam(description = "Only count reports of the last n days", required = false)
        days: Int?,
    ): ReportStatistics {
        if (days != null && days < 1) throw McpToolException("'days' must be positive")
        val conditions = listOfNotNull(
            bugId?.let { REPORT.BUG_ID.eq(BugId(it)) },
            days?.let { REPORT.DATE.greaterOrEqual(Instant.now().minus(it.toLong(), ChronoUnit.DAYS)) },
        )
        val groups = reportRepository.countGroupedBy(AppId(appId), groupBy.field, DSL.and(conditions))
            .map { (value, count) -> ReportGroup(value?.toString(), count) }
            .let { groups -> if (groupBy == StatisticsGroup.DAY) groups.sortedByDescending { it.value } else groups.sortedByDescending { it.reportCount } }
        return ReportStatistics(
            groupBy = groupBy,
            totalReports = groups.sumOf { it.reportCount },
            groups = groups.take(MAX_STATISTICS_GROUPS),
            truncated = groups.size > MAX_STATISTICS_GROUPS,
        )
    }

    private fun getVersionNames(appId: AppId): Map<VersionKey, String> = versionRepository.getVersionNames(appId).associate { it.toVersionKey() to it.name }
}

private fun VersionKey.toAppVersion(names: Map<VersionKey, String>) = AppVersion(code, flavor, names[this])

private fun <T> page(limit: Int?, offset: Int?, total: Int, fetch: (limit: Int, offset: Int) -> List<T>): Page<T> {
    val checkedLimit = limit ?: DEFAULT_LIMIT
    val checkedOffset = offset ?: 0
    if (checkedLimit !in 1..MAX_LIMIT) throw McpToolException("'limit' must be between 1 and $MAX_LIMIT")
    if (checkedOffset < 0) throw McpToolException("'offset' must not be negative")
    return Page(total, checkedOffset, fetch(checkedLimit, checkedOffset))
}

enum class BugSort(internal val field: BugStats.Sort, internal val direction: SortDirection = SortDirection.DESCENDING) {
    LATEST_REPORT(BugStats.Sort.LATEST_REPORT),
    REPORT_COUNT(BugStats.Sort.REPORT_COUNT),
    AFFECTED_INSTALLATIONS(BugStats.Sort.AFFECTED_INSTALLATIONS),
    LATEST_VERSION(BugStats.Sort.LATEST_VERSION_CODE),
    TITLE(BugStats.Sort.TITLE, SortDirection.ASCENDING),
}

enum class StatisticsGroup(internal val field: Field<*>) {
    ANDROID_VERSION(REPORT.ANDROID_VERSION),
    APP_VERSION(REPORT.VERSION_CODE),
    DEVICE(REPORT.MARKETING_DEVICE),
    PHONE_MODEL(REPORT.PHONE_MODEL),
    BRAND(REPORT.BRAND),
    EXCEPTION_CLASS(REPORT.EXCEPTION_CLASS),
    BUG(REPORT.BUG_ID),
    DAY(DSL.field("DATE({0})", String::class.java, REPORT.DATE)),
}
