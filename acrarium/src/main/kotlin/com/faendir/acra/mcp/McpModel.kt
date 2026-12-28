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

// Output of the MCP tools. The output schemas are generated from these classes.

data class AppList(val apps: List<AppSummary>)

data class AppSummary(val id: Int, val name: String, val reportCount: Int, val totalBugCount: Int, val unsolvedBugCount: Int)

/**
 * @property total number of results on all pages
 */
data class Page<T>(val total: Int, val offset: Int, val items: List<T>)

data class AppVersion(val code: Int, val flavor: String, val name: String?)

data class BugSummary(
    val id: Int,
    val title: String,
    val reportCount: Int,
    val affectedInstallations: Int,
    val latestReport: String,
    val latestVersion: AppVersion,
    val solvedVersion: AppVersion?,
)

data class BugDetails(
    val id: Int,
    val appId: Int,
    val title: String,
    val reportCount: Int,
    val affectedInstallations: Int,
    val latestReport: String?,
    val latestVersion: AppVersion,
    val solvedVersion: AppVersion?,
    val identifiers: List<BugIdentifierDetails>,
)

data class BugIdentifierDetails(val exceptionClass: String, val message: String?, val crashLine: String?, val cause: String?)

data class ReportSummary(
    val id: String,
    val bugId: Int,
    val date: String,
    val versionCode: Int,
    val versionFlavor: String,
    val androidVersion: String?,
    val phoneModel: String?,
    val marketingDevice: String,
    val installationId: String,
    val silent: Boolean,
    val exceptionClass: String,
    val message: String?,
)

/**
 * Intentionally does not include the raw content, user email and user comment, see [McpReportContentTool].
 */
data class ReportDetails(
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
    val silent: Boolean,
    val exceptionClass: String,
    val message: String?,
    val crashLine: String?,
    val cause: String?,
    val stacktrace: String,
    val stacktraceDeobfuscated: Boolean,
    val attachments: List<String>,
)

data class ReportContent(val reportId: String, val content: Map<String, Any?>)

/**
 * @property truncated whether there are more groups than returned
 */
data class ReportStatistics(val groupBy: StatisticsGroup, val totalReports: Int, val groups: List<ReportGroup>, val truncated: Boolean)

data class ReportGroup(val value: String?, val reportCount: Int)
