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

import com.faendir.acra.persistence.report.ReportRepository
import org.springframework.ai.mcp.annotation.McpTool
import org.springframework.ai.mcp.annotation.McpToolParam
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue

/**
 * Raw report content can contain personal data (e.g. user email, user comment, logcat), which agents usually forward to a model provider.
 * It is therefore only available if explicitly enabled by the operator, and not merely by a parameter which the agent could set on its own.
 */
@Component
@ConditionalOnProperty("acrarium.mcp.expose-report-content", havingValue = "true")
@PreAuthorize("isMcp()")
class McpReportContentTool(private val reportRepository: ReportRepository, private val jsonMapper: JsonMapper) {

    @McpTool(
        name = "get_report_content",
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
        val report = reportRepository.find(reportId) ?: throw notFoundOrDenied()
        val content = jsonMapper.readValue<Map<String, Any?>>(report.content.data())
        return ReportContent(report.id, if (fields != null) content.filterKeys { it in fields } else content)
    }
}
