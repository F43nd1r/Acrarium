[![Actions Status](https://img.shields.io/github/actions/workflow/status/F43nd1r/Acrarium/tests.yml?label=Tests&style=for-the-badge)](https://github.com/F43nd1r/Acrarium/actions)
[![License](https://img.shields.io/github/license/F43nd1r/Acrarium?style=for-the-badge)](https://github.com/F43nd1r/Acrarium/blob/master/LICENSE)
[![Docker Pulls](https://img.shields.io/docker/pulls/f43nd1r/acrarium?style=for-the-badge)](https://hub.docker.com/repository/docker/f43nd1r/acrarium)
[![Github Downloads](https://img.shields.io/github/downloads/F43nd1r/Acrarium/total?label=Github%20Downloads&style=for-the-badge)](https://github.com/F43nd1r/Acrarium/releases)
[![Latest Version](https://img.shields.io/docker/v/f43nd1r/acrarium?label=Latest%20version&style=for-the-badge)](https://github.com/F43nd1r/Acrarium/releases)

<h1 align=center>
<img src="acrarium/src/main/resources/META-INF/resources/images/logo.png" width=50%>
</h1>

A Backend for [ACRA](https://github.com/ACRA/acra) written in Kotlin using Spring Boot, Vaadin and MySQL

# Setup

See [Wiki Setup guide](https://github.com/F43nd1r/acra-backend/wiki/Setup-guide)

# MCP Server

Acrarium provides a read-only [MCP](https://modelcontextprotocol.io) server at `/mcp` (streamable HTTP, stateless), so AI agents can browse apps, bugs and reports.

1. As an administrator, open the *User Manager* and set the access permission of a user to *MCP* for all apps the agent may access.
   *MCP* only allows read access via MCP. Higher permissions (*VIEW*, *EDIT*, *ADMIN*) include it, but access via MCP is always read-only.
2. Configure your agent to use HTTP basic authentication, e.g. for Claude Code:
   ```
   claude mcp add --transport http acrarium https://your-acrarium-host/mcp --header "Authorization: Basic <base64 of username:password>"
   ```

Available tools: `list_apps`, `list_bugs`, `get_bug`, `list_reports`, `get_report` (de-obfuscates stacktraces if a mapping was uploaded) and `get_report_statistics`.

### Sensitive data

Agents usually forward everything they read to a model provider. Therefore, raw report content (including logcat, custom data, user email and user comment) is not accessible via MCP by default.
Note that exception messages, stacktraces and installation ids are always included, so make sure your app does not put personal data into exception messages.

To provide the raw report content with an additional tool `get_report_content`, set the access permission of a user for an app to *MCP (with raw data)*. Higher permissions do not include this, so use a separate user if necessary.

# Screenshots

###### Listing reports

![report list](screenshots/reports.png)

###### Statistics

![statistics](screenshots/statistics.png)

###### Proguard and Export Support

![admin tab](screenshots/admin.png)

###### Report Summary and Attachment Support

![report summary](screenshots/summary.png)

###### Full Report content

![report content](screenshots/details.png)

###### Dark Theme

![dark theme](screenshots/dark.png)

# Development

## Running locally

```shell
./gradlew bootRun
```

## Building release

### Jar

```shell
./gradlew bootJar -x test -Pvaadin.productionMode=true
```

### Docker Image

```shell
./gradlew bootJar -x test -Pvaadin.productionMode=true
docker build -t f43nd1r/acrarium:git acrarium
```

# License

All source code in this repository is licensed under the Apache License 2.0 (see [LICENSE](LICENSE))

# Credits

Thanks to

- [Mirza Zulfan](https://github.com/mirzazulfan) for creating the logo.
- [aptly-io](https://github.com/aptly-io) (Dutch), [Federico Iosue](https://github.com/federicoiosue) (Italian), [Astarivi](https://github.com/astarivi) (
  Spanish), [iisimpler](https://github.com/iisimpler) (Chinese) for contributing to localization.
