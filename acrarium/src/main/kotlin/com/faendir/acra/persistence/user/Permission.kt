/*
 * (C) Copyright 2022-2026 Lukas Morawietz (https://github.com/F43nd1r)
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
package com.faendir.acra.persistence.user

import com.faendir.acra.persistence.app.AppId
import org.springframework.security.core.GrantedAuthority

data class Permission(
    val appId: AppId,
    val level: Level
) : GrantedAuthority {
    override fun getAuthority(): String {
        return "PERMISSION_" + level.name + "_" + appId
    }

    /**
     * Ordered, each level includes the previous ones, except for [MCP_WITH_REPORT_CONTENT] which always has to be granted explicitly.
     */
    enum class Level {
        NONE,

        /**
         * Read access via the MCP endpoint only, but neither via UI nor REST API.
         */
        MCP,

        /**
         * Like [MCP], but including raw report content, which can contain personal data.
         */
        MCP_WITH_REPORT_CONTENT,
        VIEW,
        EDIT,
        ADMIN
    }
}