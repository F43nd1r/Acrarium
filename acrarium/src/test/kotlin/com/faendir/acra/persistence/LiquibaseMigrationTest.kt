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
package com.faendir.acra.persistence

import liquibase.Contexts
import liquibase.LabelExpression
import liquibase.Liquibase
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import org.junit.jupiter.api.Test
import org.testcontainers.containers.MySQLContainer
import org.testcontainers.utility.DockerImageName
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isEqualTo

class LiquibaseMigrationTest {
    @Test
    fun `should migrate reports with multiple devices for one model`() {
        MySQLContainer(DockerImageName.parse("mysql:8.0.39"))
            .withDatabaseName("acrarium")
            .withCommand("--log-bin-trust-function-creators=1")
            .use { container ->
                container.start()
                container.createConnection("").use { connection ->
                    val database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(connection))
                    Liquibase("db/db.changelog-master.yml", ClassLoaderResourceAccessor(), database).use { liquibase ->
                        // The first 18 changesets are the complete 1.9 schema.
                        liquibase.update(18, Contexts(), LabelExpression())
                        connection.createStatement().use { statement ->
                            statement.executeUpdate("INSERT INTO user (username, password) VALUES ('reporter', 'password')")
                            statement.executeUpdate("INSERT INTO app (name, reporter_username) VALUES ('app', 'reporter')")
                            statement.executeUpdate("INSERT INTO version (code, name, app_id) VALUES (1, 'version', 1)")
                            statement.executeUpdate("INSERT INTO bug (title, app_id) VALUES ('bug', 1)")
                            statement.executeUpdate("INSERT INTO stacktrace (bug_id, stacktrace, version_id, class) VALUES (1, 'Exception: message', 1, 'Exception')")
                            statement.executeUpdate(
                                "INSERT INTO report (id, content, date, phone_model, installation_id, stacktrace_id, device, is_silent) " +
                                        "VALUES ('report', JSON_OBJECT('STACK_TRACE', 'Exception: message'), NOW(), 'model', 'installation', 1, 'device-a', FALSE)"
                            )
                            statement.executeUpdate("INSERT INTO device (device, model, marketing_name) VALUES ('device-a', 'model', 'Correct device')")
                            statement.executeUpdate("INSERT INTO device (device, model, marketing_name) VALUES ('device-b', 'model', 'Other device')")
                        }

                        liquibase.update(Contexts(), LabelExpression())

                        connection.createStatement().use { statement ->
                            statement.executeQuery("SELECT marketing_device FROM report WHERE id = 'report'").use { result ->
                                result.next()
                                expectThat(result.getString("marketing_device")).isEqualTo("Correct device")
                            }
                            statement.executeUpdate(
                                "UPDATE DATABASECHANGELOG SET MD5SUM = '9:4ba63fc628568ef898e8c650fe6425e3' " +
                                        "WHERE id = '2.0.0-expand-report-table' AND author = 'f43nd1r'"
                            )
                        }

                        liquibase.update(Contexts(), LabelExpression())
                    }
                }
            }
    }

    @Test
    fun `should replace mcp role with permission level`() {
        MySQLContainer(DockerImageName.parse("mysql:8.0.39"))
            .withDatabaseName("acrarium")
            .withCommand("--log-bin-trust-function-creators=1")
            .use { container ->
                container.start()
                container.createConnection("").use { connection ->
                    val database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(connection))
                    Liquibase("db/db.changelog-master.yml", ClassLoaderResourceAccessor(), database).use { liquibase ->
                        val previousChangeSets = liquibase.listUnrunChangeSets(Contexts(), LabelExpression())
                            .indexOfFirst { it.id == "2.0.0-replace-mcp-role-with-permission-level" }
                        liquibase.update(previousChangeSets, Contexts(), LabelExpression())
                        connection.createStatement().use { statement ->
                            statement.executeUpdate(
                                "INSERT INTO user (username, password) VALUES ('mcp-only', ''), ('mcp-and-ui', ''), ('ui-only', ''), ('reporter1', ''), ('reporter2', '')"
                            )
                            statement.executeUpdate("INSERT INTO app (id, name, reporter_username) VALUES (1, 'app1', 'reporter1'), (2, 'app2', 'reporter2')")
                            statement.executeUpdate(
                                "INSERT INTO user_roles (user_username, roles) VALUES " +
                                        "('mcp-only', 'MCP'), ('mcp-and-ui', 'MCP'), ('mcp-and-ui', 'USER'), ('ui-only', 'USER'), ('reporter1', 'REPORTER')"
                            )
                            statement.executeUpdate(
                                "INSERT INTO user_permissions (user_username, app_id, level) VALUES " +
                                        "('mcp-only', 1, 'EDIT'), ('mcp-only', 2, 'NONE'), ('mcp-and-ui', 1, 'EDIT'), ('ui-only', 1, 'VIEW')"
                            )
                        }

                        liquibase.update(Contexts(), LabelExpression())

                        connection.createStatement().use { statement ->
                            val roles = statement.executeQuery("SELECT user_username, roles FROM user_roles").use { result ->
                                generateSequence { if (result.next()) result.getString(1) to result.getString(2) else null }.toList()
                            }
                            expectThat(roles).containsExactlyInAnyOrder(
                                "mcp-only" to "USER", "mcp-and-ui" to "USER", "ui-only" to "USER", "reporter1" to "REPORTER"
                            )
                            val permissions = statement.executeQuery("SELECT user_username, app_id, level FROM user_permissions").use { result ->
                                generateSequence { if (result.next()) Triple(result.getString(1), result.getInt(2), result.getString(3)) else null }.toList()
                            }
                            expectThat(permissions).containsExactlyInAnyOrder(
                                Triple("mcp-only", 1, "MCP"), Triple("mcp-only", 2, "NONE"), Triple("mcp-and-ui", 1, "EDIT"), Triple("ui-only", 1, "VIEW")
                            )
                        }
                    }
                }
            }
    }
}
