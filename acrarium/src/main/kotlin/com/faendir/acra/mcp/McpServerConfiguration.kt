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

import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.server.McpServer
import io.modelcontextprotocol.server.McpStatelessSyncServer
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport
import io.modelcontextprotocol.spec.McpSchema
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.info.BuildProperties
import org.springframework.boot.web.servlet.ServletRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Exposes a stateless MCP server (streamable HTTP transport) at [MCP_PATH].
 *
 * Authentication is done by spring security (see [com.faendir.acra.security.WebSecurityConfiguration]).
 * The transport blocks on the request thread and tools are executed immediately, so the security context of the request applies to the tools.
 */
@Configuration
class McpServerConfiguration {
    @Bean
    fun mcpTransport(): HttpServletStatelessServerTransport = HttpServletStatelessServerTransport.builder()
        .jsonMapper(McpJsonDefaults.getMapper())
        .messageEndpoint("/$MCP_PATH")
        .build()

    @Bean
    fun mcpServlet(mcpTransport: HttpServletStatelessServerTransport): ServletRegistrationBean<HttpServletStatelessServerTransport> =
        ServletRegistrationBean(mcpTransport, "/$MCP_PATH").apply { setName("mcpServlet") }

    @Bean(destroyMethod = "close")
    fun mcpServer(mcpTransport: HttpServletStatelessServerTransport, mcpTools: McpTools, buildProperties: ObjectProvider<BuildProperties>): McpStatelessSyncServer =
        McpServer.sync(mcpTransport)
            .serverInfo("acrarium", buildProperties.ifAvailable?.version ?: "unknown")
            .instructions(INSTRUCTIONS)
            .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
            // keep tool execution on the request thread, so the security context is available
            .immediateExecution(true)
            .tools(mcpTools.specifications())
            .build()

    companion object {
        const val MCP_PATH = "mcp"

        private val INSTRUCTIONS = """
            Acrarium is a backend for ACRA, collecting crash reports of Android apps.
            Reports are grouped into bugs (same exception and crash location) per app.
            Typical workflow: list_apps -> list_bugs (e.g. unsolved_only, sorted by report_count) -> get_bug -> list_reports with bug_id -> get_report.
            Use get_report_statistics to find out which Android versions, devices or app versions are affected.
            You only see the apps an administrator granted you access to. All tools are read-only.
        """.trimIndent()
    }
}
