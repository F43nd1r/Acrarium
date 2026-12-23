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
import com.faendir.acra.persistence.user.Permission
import com.faendir.acra.persistence.user.Role
import com.faendir.acra.persistence.user.UserRepository
import org.apache.commons.text.RandomStringGenerator
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.Base64

/**
 * Manages technical users which agents use to access the MCP endpoint.
 *
 * MCP users only have [Role.MCP], so they can neither log into the UI nor use the REST API.
 * They can only see apps for which they were explicitly granted [Permission.Level.VIEW].
 */
@Service
class McpUserService(private val userRepository: UserRepository, private val randomStringGenerator: RandomStringGenerator) {

    /**
     * @return the generated credentials, or null if the user could not be created (e.g. because the username is taken)
     */
    @Transactional
    @PreAuthorize("isAdmin()")
    fun create(username: String, appIds: Collection<AppId>): McpCredentials? {
        val password = randomStringGenerator.generate(PASSWORD_LENGTH)
        if (!userRepository.create(username, password, null, Role.MCP)) return null
        val name = username.lowercase()
        for (appId in appIds) {
            userRepository.setPermission(name, appId, Permission.Level.VIEW)
        }
        return McpCredentials(name, password)
    }

    /**
     * Invalidates the current password of an MCP user and generates a new one.
     */
    @Transactional
    @PreAuthorize("isAdmin()")
    fun regeneratePassword(username: String): McpCredentials {
        require(isMcpUser(username)) { "$username is not an MCP user" }
        val password = randomStringGenerator.generate(PASSWORD_LENGTH)
        userRepository.update(username, password, null)
        return McpCredentials(username, password)
    }

    private fun isMcpUser(username: String) = userRepository.getAuthorities(username).contains(Role.MCP)

    companion object {
        const val PASSWORD_LENGTH = 32
        private val USERNAME_REGEX = Regex("[a-zA-Z0-9._-]+")

        /**
         * Usernames are used in HTTP basic auth, so they must not contain ':' or whitespace.
         */
        fun isValidUsername(username: String) = USERNAME_REGEX.matches(username)
    }
}

data class McpCredentials(val username: String, val rawPassword: String) {
    val authorizationHeader: String
        get() = "Basic " + Base64.getEncoder().encodeToString("$username:$rawPassword".toByteArray(Charsets.UTF_8))
}
