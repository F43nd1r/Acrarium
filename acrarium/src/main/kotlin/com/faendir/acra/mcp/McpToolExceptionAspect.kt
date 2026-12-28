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

import io.github.oshai.kotlinlogging.KotlinLogging
import org.aspectj.lang.ProceedingJoinPoint
import org.aspectj.lang.annotation.Around
import org.aspectj.lang.annotation.Aspect
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component

private val logger = KotlinLogging.logger {}

/**
 * An exception with a message which is safe and useful to be returned to the agent.
 */
class McpToolException(message: String) : RuntimeException(message)

/**
 * Spring AI returns the messages of all exceptions (including their root cause) to the agent.
 * As these can contain internals like SQL statements or report data, only messages explicitly intended for the agent are passed on.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class McpToolExceptionAspect {
    @Around("@annotation(org.springframework.ai.mcp.annotation.McpTool)")
    fun translateExceptions(joinPoint: ProceedingJoinPoint): Any? = try {
        joinPoint.proceed()
    } catch (e: McpToolException) {
        throw e
    } catch (_: AccessDeniedException) {
        throw notFoundOrDenied()
    } catch (e: Exception) {
        logger.error(e) { "MCP tool ${joinPoint.signature.name} failed" }
        throw McpToolException("Internal error")
    }
}

/**
 * Agents don't get to know if something exists in apps they can't access.
 */
internal fun notFoundOrDenied() = McpToolException("The requested resource does not exist or you do not have permission to access it.")
