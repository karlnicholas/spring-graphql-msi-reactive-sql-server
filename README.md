# spring-graphql-msi-reactive-sql-server

A Spring Boot demonstration of a reactive GraphQL API on Azure SQL Database using Azure Managed Identity (MSI) with the [mssqllib](http://www.mssqllib.org) R2DBC driver.

[mssqllib](http://www.mssqllib.org) is a public-domain R2DBC driver for SQL Server. It speaks TDS over JDK NIO sockets and Reactor. Managed Identity token acquisition is built into the driver (`IDENTITY_ENDPOINT`/`IDENTITY_HEADER` on App Service & Container Apps, or IMDS `169.254.169.254` on VMs & ACI)—there is no MSAL, Azure Identity SDK, Flyway, or JDBC dependency.

## What the demo does

HTTP and WebSocket run on WebFlux. `spring-boot-starter-graphql` serves the library catalog schema (`POST /graphql`, WebSocket subscriptions at `/graphql`, printed schema at `/graphql/schema`). Queries go through `DatabaseClient` and the mssqllib driver.

The catalog uses three tables:

| Table | Role |
| --- | --- |
| `dbo.author` | A person who wrote books |
| `dbo.book` | A book, with a foreign key to its author |
| `dbo.review` | A short note on a book |

Nested fields (`Author.books`, `Book.author`, `Book.reviews`, `Review.book`) are loaded with `@BatchMapping` so one query across related records issues one `SELECT` per nested level rather than N+1 queries.

`SchemaInitializer` creates `dbo.author`, `dbo.book`, `dbo.review`, their indexes, and seed rows (Ursula K. Le Guin with two books, Octavia E. Butler with one book, and three sample reviews) over R2DBC on startup if absent (`app.schema.init=true`), avoiding Flyway/JDBC so no `mssql-jdbc` or `msal4j` dependency is needed.

Diagnostic and Spring Boot Actuator endpoints expose the Azure Managed Identity host environment, authenticated SQL principal, SPID, health, and R2DBC pool state.

## Prerequisites

- Java 17
- An Azure SQL Database with a Microsoft Entra Administrator configured
- An Azure compute host with Managed Identity enabled (Azure Container Apps, App Service, ACI, or VM) that can reach `<server>.database.windows.net:1433`

Managed Identity tokens are minted by the Azure host itself—this application cannot authenticate to Azure SQL with Managed Identity from a local workstation.

## One-time Azure SQL setup

Connect to your Azure SQL database as the **Microsoft Entra Administrator** and run `sql/setup-azure.sql` (replacing `<managed-identity-name>` with the Azure resource name for system-assigned MI, or the User-Assigned Managed Identity name for user-assigned MI):

```sql
CREATE USER [<managed-identity-name>] FROM EXTERNAL PROVIDER;
ALTER ROLE db_owner ADD MEMBER [<managed-identity-name>];
```

## Build and deploy

Package the Spring Boot fat jar:

```text
mvnw clean package
```

Then deploy either:

- **Container (Azure Container Apps / ACI):** build and push `Dockerfile` to Azure Container Registry (`docker build -t <acr>.azurecr.io/spring-graphql-msi-reactive-sql-server:latest .`)
- **App Service:** deploy `target/spring-graphql-msi-reactive-sql-server-0.0.1-SNAPSHOT.jar` directly (`az webapp deploy`)

Configure these app settings / environment variables on the Azure host:

```text
AZURE_SQL_HOST=<your-server>.database.windows.net
AZURE_SQL_DATABASE=<your-database>
# Optional: set only when using a user-assigned Managed Identity
AZURE_MSI_CLIENT_ID=<user-assigned-identity-client-id>
# Optional: tune pool size for load / performance testing (default 4)
SPRING_R2DBC_POOL_MAX_SIZE=20
# Optional: enable GraphiQL browser UI at /graphiql (default false)
SPRING_GRAPHQL_GRAPHIQL_ENABLED=true
```

## Verify the deployed Azure service remotely

From your workstation, run the remote smoke test against the deployed URL:

```text
mvnw test -Dtest=DeployedGraphqlMsiSmokeTests -Dapp.baseUrl=https://<your-deployed-host>
```

Or check endpoints directly with `curl`:

```text
curl https://<your-deployed-host>/diagnostics/env

curl https://<your-deployed-host>/diagnostics/db

curl https://<your-deployed-host>/diagnostics/pool

curl https://<your-deployed-host>/diagnostics/performance

curl https://<your-deployed-host>/actuator/health

curl https://<your-deployed-host>/actuator/metrics/r2dbc.pool.acquired

curl https://<your-deployed-host>/actuator/metrics/r2dbc.mssql.connection

curl https://<your-deployed-host>/actuator/metrics/r2dbc.mssql.token.acquisition

curl https://<your-deployed-host>/actuator/metrics/r2dbc.mssql.statement.execute

curl https://<your-deployed-host>/graphql/schema

curl -X POST https://<your-deployed-host>/graphql -H "Content-Type: application/json" -d "{\"query\":\"{ book(id: \\\"1\\\") { title publishedYear author { firstName lastName } reviews { reviewer rating comment } } }\"}"
```

`/diagnostics/db` returns the SQL Server principal (`SUSER_SNAME()`), database name, SPID, and boolean-only flags showing whether `IDENTITY_ENDPOINT`/`IDENTITY_HEADER` (App Service / Container Apps) or IMDS is active. Neither `IDENTITY_HEADER` nor any JWT is ever logged or returned.

`requests.http` contains sample GraphQL HTTP requests for the IntelliJ HTTP Client.

## Performance observability & Azure Monitor

`MsiR2dbcConfiguration` registers `R2dbcPerformanceMonitor` on `TdsLibOptions.PERFORMANCE_LOG_CALLBACK` (added in `r2dbc-mssql` `1.0.9`, modeled on Microsoft JDBC's `PerformanceLogCallback` with zero external observability dependencies in the driver). Each completed TDS phase is published to Spring Boot's Micrometer `MeterRegistry` and summarized at `/diagnostics/performance`:

| Driver activity | Micrometer metric | What it measures |
| --- | --- | --- |
| `CONNECTION` | `r2dbc.mssql.connection` | Total time to open a usable Azure SQL connection (including routing redirect & retries) |
| `PRELOGIN` | `r2dbc.mssql.prelogin` | TDS `PRELOGIN` negotiation |
| `TLS_HANDSHAKE` | `r2dbc.mssql.tls.handshake` | TLS handshake duration |
| `LOGIN` | `r2dbc.mssql.login` | TDS `LOGIN7` + `FEDAUTH` exchange |
| `TOKEN_ACQUISITION` | `r2dbc.mssql.token.acquisition` | Managed Identity token fetch from `IDENTITY_ENDPOINT` / IMDS |
| `STATEMENT_QUEUED` | `r2dbc.mssql.statement.queued` | Logical statement, batch, cursor, or transaction command queued for execution (`durationNanos = 0`, paired 1:1 with `STATEMENT_EXECUTE`) |
| `STATEMENT_REQUEST_BUILD` | `r2dbc.mssql.statement.request.build` | Client-side TDS packet encoding |
| `STATEMENT_FIRST_SERVER_RESPONSE` | `r2dbc.mssql.statement.first.server.response` | Wire time to first response packet from Azure SQL (TTFB) |
| `STATEMENT_EXECUTE` | `r2dbc.mssql.statement.execute` | Total reactive statement/transaction execution duration |

All metrics carry low-cardinality tags (`database`, `statementType`, `outcome`, `serverError`) and never record `IDENTITY_HEADER`, tokens, or secrets.

### Wiring into Azure Monitor / Application Insights

Because `R2dbcPerformanceMonitor` publishes to Micrometer's `Metrics.globalRegistry` (which fans out to both Spring's `SimpleMeterRegistry` for `/actuator/metrics` and the agent's `AzureMonitorMeterRegistry`), no Azure Monitor SDK dependency is required in `pom.xml`:

- **Azure App Service**: Enable **Application Insights** on the Web App in the Azure Portal (or set `APPLICATIONINSIGHTS_CONNECTION_STRING` and `ApplicationInsightsAgent_EXTENSION_VERSION=~3`). App Service automatically attaches the Application Insights Java 3.x agent, which exports all `r2dbc.mssql.*` timers into Application Insights `customMetrics` (with dots normalized to underscores: `r2dbc_mssql_*`).
- **Azure Container Apps / AKS / VM**: Set `APPLICATIONINSIGHTS_CONNECTION_STRING` and attach the Application Insights Java 3.x agent via `JAVA_TOOL_OPTIONS=-javaagent:/path/to/applicationinsights-agent.jar` (honored automatically by `Dockerfile`'s `java -jar app.jar`), or scrape/export via OpenTelemetry.

Verify `applicationInsightsConfigured: true` on `/diagnostics/env` and `"AzureMonitorMeterRegistry"` in `meterRegistries` on `/diagnostics/performance`, send GraphQL queries, and inspect both Spring GraphQL and `r2dbc_mssql_*` timers in **Azure Monitor → Application Insights → Metrics** (Log-based / `azure.applicationinsights`) or query **Logs (KQL)**:

```kusto
customMetrics
| where name startswith "r2dbc_mssql_"
| summarize count = sum(valueCount), avgMs = sum(valueSum) / sum(valueCount), maxMs = max(valueMax)
    by name, tostring(customDimensions.outcome), tostring(customDimensions.statementType)
| order by name asc
```

## Local tests

`mvnw test` runs offline without Azure:

- `LibraryGraphqlControllerTests`: GraphQL slice tests covering queries, `@BatchMapping` loaders, mutations, subscriptions, and exception handling.
- `SpringGraphqlMsiContextTests`: starts the Spring Boot context with `app.schema.init=false` to verify `r2dbc-mssql` (`ActiveDirectoryManagedIdentity`), `r2dbc-pool`, `/graphql/schema`, `/diagnostics/env`, `/diagnostics/pool`, and `/diagnostics/performance` wire cleanly.

## The driver in this project

`application.properties` configures Managed Identity directly on the R2DBC URL:

```text
spring.r2dbc.url=r2dbc:mssql://${AZURE_SQL_HOST:localhost}:1433/${AZURE_SQL_DATABASE:demographqlreactive}?authentication=ActiveDirectoryManagedIdentity
```

`MsiR2dbcConfiguration` wires `TdsLibOptions.PERFORMANCE_LOG_CALLBACK` (`R2dbcPerformanceMonitor`) and optionally sets `TdsLibOptions.MSI_CLIENT_ID` when `AZURE_MSI_CLIENT_ID` is non-blank. System-assigned Managed Identity needs no credentials at all.

This project targets `org.mssqllib.r2dbc.mssql:r2dbc-mssql:1.0.9`.

Keep `io.r2dbc:r2dbc-mssql` off this classpath. `reactor-core` is excluded from `r2dbc-mssql` so Spring Boot's Reactor BOM wins.

`Statement.returnGeneratedValues` throws on this driver, so inserts and updates in `LibraryRepository` use `DatabaseClient` SQL with `OUTPUT INSERTED`.

More Spring Boot wiring and authentication details are on [mssqllib.org](http://www.mssqllib.org/spring.html).

## Layout

```text
src/main/java/.../catalog          rows, SQL, and write rules
src/main/java/.../graphql          query, mutation, subscription, and batch loaders
src/main/resources/graphql         schema.graphqls
sql/setup-azure.sql                one-time Azure SQL Entra user & optional DDL
Dockerfile                         container image for Azure Container Apps / ACI
```
