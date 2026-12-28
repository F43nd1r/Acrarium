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

import com.faendir.acra.persistence.user.Role
import com.faendir.acra.security.SecurityUtils
import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification
import org.springframework.ai.mcp.customizer.McpServerCustomizer
import org.springframework.boot.info.BuildProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * The server itself is auto-configured by Spring AI, see spring.ai.mcp.server in default.yml.
 */
@Configuration
class McpServerConfiguration {
    @Bean
    fun mcpServerCustomizer(buildProperties: BuildProperties): McpServerCustomizer<StatelessSyncSpecification> = McpServerCustomizer {
        it.serverInfo("acrarium", buildProperties.version ?: "unknown")
        // only hides the tool, access is enforced by the tool itself
        it.addToolFilter { _, tool -> tool.name() != REPORT_CONTENT_TOOL_NAME || SecurityUtils.hasRole(Role.MCP_REPORT_CONTENT) }
    }

    companion object {
        const val MCP_PATH = "mcp"
    }
}
