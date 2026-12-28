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

import com.faendir.acra.persistence.app.AppId
import com.faendir.acra.persistence.report.ReportRepository
import com.faendir.acra.persistence.user.Permission
import com.faendir.acra.security.SecurityUtils
import org.springframework.ai.mcp.annotation.McpTool
import org.springframework.ai.mcp.annotation.McpToolParam
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.GrantedAuthority
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue

internal const val REPORT_CONTENT_TOOL_NAME = "get_report_content"

/**
 * Only granted to requests to the MCP endpoint, for apps with [Permission.Level.MCP_WITH_REPORT_CONTENT].
 */
data class McpReportContentPermission(val appId: AppId) : GrantedAuthority {
    override fun getAuthority(): String = "MCP_REPORT_CONTENT_$appId"
}

/**
 * Raw report content can contain personal data (e.g. user email, user comment, logcat), which agents usually forward to a model provider.
 * It is therefore only available for apps where an administrator explicitly granted it, and not merely by a parameter which the agent could set on its own.
 */
@Component
@PreAuthorize("isUser()")
class McpReportContentTool(private val reportRepository: ReportRepository, private val jsonMapper: JsonMapper) {

    @McpTool(
        name = REPORT_CONTENT_TOOL_NAME,
        title = "Get raw report content",
        description = "Returns the raw ACRA report content (device info, logcat, custom data, ...) of a crash report. " +
                "This can be large and contain personal data, so only request the fields you need.",
        annotations = McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        generateOutputSchema = true,
    )
    fun getReportContent(
        @McpToolParam(description = "Id of the report, as returned by list_reports")
        reportId: String,
        @McpToolParam(description = "Only return these top-level fields, e.g. [\"LOGCAT\", \"CUSTOM_DATA\", \"BUILD_CONFIG\"]. Defaults to all fields.", required = false)
        fields: List<String>?,
    ): ReportContent {
        val report = reportRepository.find(reportId)?.takeIf { McpReportContentPermission(it.appId) in SecurityUtils.getAuthorities() } ?: throw notFoundOrDenied()
        val content = jsonMapper.readValue<Map<String, Any?>>(report.content.data())
        return ReportContent(report.id, if (fields != null) content.filterKeys { it in fields } else content)
    }
}
