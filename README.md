# trade-imports-address-book

Org-scoped address book API for EUDP Live Animals (EUDPA-58). A Java 25 / Spring Boot 3.5
service backed by MongoDB. Each organisation owns a flat list of addresses (the Standard Address
Block) and, as its own collection and route, its transporters: created, listed, searched, updated,
and soft-deleted via REST. A transporter carries an intrinsic private-or-commercial type and a
commercial one's approval number; it holds no roles and is never an address.

* [Prerequisites](#prerequisites)
* [Running the local stack](#running-the-local-stack)
* [Running natively](#running-natively)
* [Security and trust boundary](#security-and-trust-boundary)
* [API overview](#api-overview)
* [MongoDB](#mongodb)
* [Testing](#testing)
* [OpenAPI contract](#openapi-contract)
* [Soft delete (tombstones)](#soft-delete-tombstones)
* [Indexes](#indexes)
* [Licence](#licence)

## Prerequisites

- **Java 25** (Corretto recommended — matches CI)
- **Maven 3.9+**
- **Docker** (for Testcontainers integration tests, repo `compose.yml`, or the workspace stack)

## Running the local stack

### Repo Docker Compose (recommended)

This repo includes a standalone [compose.yml](compose.yml) with Floci, MongoDB, and the service.
The compose file builds the Dockerfile `dev-run` stage and bind-mounts `./src` for hot reload via
[docker/dev-run.sh](docker/dev-run.sh):

```bash
docker compose up --build -d
```

The service listens on **http://localhost:8089**. Health check: `GET /health`.

Interactive Swagger UI is available at **http://localhost:8089/swagger-ui.html** when
`SPRING_PROFILES_ACTIVE=local` (set by default in `compose.yml`).

### Workspace stack

This service is wired into the full EUDP stack in
[DEFRA/trade-imports-workspace](https://github.com/DEFRA/trade-imports-workspace)
(`docker/stack/backend.compose.yml`, port **8089**). Use repo Docker Compose above when you only
need address-book plus MongoDB.

From the workspace root:

```bash
tim docker up                                # published images (:latest)
tim docker up -b feat/EUDPA-58-address-book  # branch-tagged images where available
tim docker dev                               # build from local source under repos/
tim docker up -e address-book                # run this service natively instead
tim docker down                              # tear down and wipe volumes
```

The Dockerfile `dev-run` stage supports `tim docker dev` hot reload; recreate the container
after `pom.xml` dependency changes.

To run only the infrastructure this service needs (MongoDB + Floci):

```bash
tim docker up --profile database --profile infrastructure
```

## Running natively

Start MongoDB (see [MongoDB](#mongodb)), then:

```bash
export SPRING_PROFILES_ACTIVE=local
export MONGO_URI=mongodb://localhost:27017
export MONGO_DATABASE=trade-imports-address-book

./mvnw spring-boot:run
```

Or use the dev Dockerfile stage for hot reload against a bind-mounted `src/` tree — see
[docker/dev-run.sh](docker/dev-run.sh).

## Security and trust boundary

This service has **no Spring Security layer** and does not validate JWTs or API keys. Tenant
isolation relies entirely on a trusted-forwarded-header contract:

| Responsibility | Owner |
| --- | --- |
| Authenticate the caller (Defra ID / OIDC) | CDP ingress or calling BFF (e.g. ins-frontend) |
| Strip client-supplied `Trade-Imports-Organisation-Id` | Same upstream hop |
| Set `Trade-Imports-Organisation-Id` from the verified session | Same upstream hop |
| Block direct pod/port access without passing through the gateway | CDP network policy |

`Trade-Imports-Organisation-Id` is the tenant key for every operation. The
[`IdentityHeaderFilter`](src/main/java/uk/gov/defra/trade/imports/addressbook/filter/IdentityHeaderFilter.java)
reads this header on every `/organisation/**` request and scopes all reads and writes to that
organisation id.

`AddressRepository` extends Spring Data's bare `Repository`, not `CrudRepository`, so it
inherits no unscoped `findById`, `deleteById` or `deleteAll`. It declares `save` and queries that
take an organisation id, so no code path reads or deletes another organisation's addresses by
address id alone. The list query is a custom repository fragment (`AddressListQuery`) that takes
the organisation id and always scopes by it and by `ACTIVE` status.

**Filter behaviour**

- Missing, blank or malformed header → **400** bad-request
- Header value does not match path `{orgId}` → **404** (no cross-org existence disclosure)

**Production requirement:** callers must not reach this service without the upstream hop above.
Any direct HTTP client that can hit the service port can read, create, update or delete any
organisation's address data by setting one header. Document this boundary in runbooks and enforce
it with ingress/network policy — the service cannot defend itself against a trusted-network
violation without adding a resource server (deferred for this ticket).

## API overview

All routes under `/organisation/{orgId}/addresses` require the trusted identity header
`Trade-Imports-Organisation-Id`. The path `orgId` must match the header value; a mismatch
returns **404** (no existence disclosure).

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/organisation/{orgId}/addresses` | Paginated list of live addresses (newest first) |
| `POST` | `/organisation/{orgId}/addresses` | Create an address |
| `GET` | `/organisation/{orgId}/addresses/{address-id}` | Fetch one address (tombstones included) |
| `PUT` | `/organisation/{orgId}/addresses/{address-id}` | Full replace of mutable fields |
| `DELETE` | `/organisation/{orgId}/addresses/{address-id}` | Soft delete (idempotent 204) |

**List query parameters**

| Parameter | Description |
| --- | --- |
| `page` | 1-based page number (default `1`) |
| `pageSize` | Addresses a page, from `1` to `100` (default `25`); any other value is a `400` |
| `q` | Case-insensitive partial search over `name`, `addressLine1`, `addressLine2`, `townOrCity`, `county` and `postcode` |
| `countryCode` | One or more ISO country codes (repeat the parameter). Alone, it lists the addresses in any of them. With `q` or `searchRole`, an address matches when the search term appears in a searched field, its stored `countryCode` is one of them **or** it holds a search role (OR semantics, not AND) |
| `role` | One or more roles (repeat the parameter): `PLACE_OF_ORIGIN`, `CONSIGNOR`, `PLACE_OF_DESTINATION`, `CONSIGNEE` or `IMPORTER`. Lists only the addresses holding any of them, across every page. It narrows the search (`q`, `countryCode` and `searchRole`), an address with no roles never matches it, and an unknown value is a `400`. Without it, every live address is listed |
| `searchRole` | One or more roles (repeat the parameter), with the same values as `role`. An address holding any of them matches the search, as one matching `q` or `countryCode` does (OR semantics). Alone, it lists the addresses holding any of them. An unknown value is a `400` |

**Wire conventions**

- JSON properties are **camelCase** (e.g. `addressLine1`, `countryCode`, `pageSize`).
- `countryCode` is stored and returned as a **2-character ISO code**; display names come from
  reference-data / the frontend.
- List responses are a top-level object (`items`, `page`, `pageSize`, `totalItems`, `totalPages`),
  never a bare array.
- Soft-deleted addresses expose `deleted: true` on read; the internal `status` enum is not on the wire.
- Validation failures return **400** `application/problem+json` with a camelCase `errors` map.
- `roles` (a list of at least one) is required on create and update. Each role is one of
  `PLACE_OF_ORIGIN`, `CONSIGNOR`, `PLACE_OF_DESTINATION`, `CONSIGNEE` or
  `IMPORTER`: a party a notification can choose the address for. A repeated role collapses to
  its first occurrence. A missing list, or a value outside it, is a **400** validation problem keyed
  by `roles`, and nothing is saved. An update replaces the roles.
- The address book enforces one rule on create and update (see [Role rules](#role-rules)): an
  address's roles must all come from one group (**400** keyed by `roles`: "An address can only have
  roles from one group").
- An `addressType` in a body is ignored.

**Example — create an address**

```bash
curl -s -X POST "http://localhost:8089/organisation/{orgId}/addresses" \
  -H "Content-Type: application/json" \
  -H "Trade-Imports-Organisation-Id: {orgId}" \
  -d '{
    "name": "Highland Livestock Ltd",
    "addressLine1": "14 Drover'\''s Way",
    "townOrCity": "Inverness",
    "postcode": "IV2 3JH",
    "countryCode": "GB",
    "phone": "+44 1463 234567",
    "email": "exports@example.com",
    "roles": ["CONSIGNEE", "IMPORTER"]
  }'
```

### Role rules

The rule belongs to the address book. Each `AddressRole` names its one group (`RoleGroup`), so a new
role cannot be added without a group. The grouping is internal: it is not part of the API, and a
caller only sees it as a refusal.

| Group | Roles |
| --- | --- |
| Sending | `PLACE_OF_ORIGIN`, `CONSIGNOR` |
| Receiving | `CONSIGNEE`, `IMPORTER`, `PLACE_OF_DESTINATION` |

- An address's roles must all come from one group.
- An address in any group can be in any country.

## Transporters

All routes under `/organisation/{orgId}/transporters` require the same trusted identity header and
the same path-against-header authorisation as `/addresses`. A transporter is its own record, scoped
to the caller's organisation: it carries the Standard Address Block fields, an intrinsic
private-or-commercial `type` and, for a commercial transporter, an `approvalNumber`. It holds no
`roles` and no address `type` in the `/addresses` sense.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/organisation/{orgId}/transporters` | Paginated list of live transporters (newest first) |
| `POST` | `/organisation/{orgId}/transporters` | Create a transporter |
| `GET` | `/organisation/{orgId}/transporters/{transporter-id}` | Fetch one transporter (tombstones included) |
| `PUT` | `/organisation/{orgId}/transporters/{transporter-id}` | Full replace of mutable fields |
| `DELETE` | `/organisation/{orgId}/transporters/{transporter-id}` | Soft delete (idempotent 204) |

**List query parameters**

| Parameter | Description |
| --- | --- |
| `page`, `pageSize` | Same bounds and default as `/addresses` |
| `q` | Case-insensitive partial search over `name`, `addressLine1`, `addressLine2`, `townOrCity`, `county`, `postcode` and `approvalNumber` |
| `countryCode` | One or more country codes (repeat the parameter) |
| `type` | One or more of `PRIVATE`, `COMMERCIAL` (repeat the parameter). Lists only transporters of those types, across every page. An unknown value is a `400` |
| `searchType` | Same values as `type`. A transporter of any of them matches the search, as one matching `q` or `countryCode` does |

**Rules**

- `type` is required: `PRIVATE` or `COMMERCIAL`.
- A commercial transporter requires `approvalNumber`; a private one must not carry one. Both are
  `400` validation problems keyed by `approvalNumber`.
- A commercial transporter's `countryCode` is fixed to Northern Ireland (`GB-NIR`); any other value
  is a `400` keyed by `countryCode`. A private transporter's `countryCode` is presence-only.
- A soft-deleted transporter's approval number is unaffected by the delete.

**Example — create a commercial transporter**

```bash
curl -s -X POST "http://localhost:8089/organisation/{orgId}/transporters" \
  -H "Content-Type: application/json" \
  -H "Trade-Imports-Organisation-Id: {orgId}" \
  -d '{
    "name": "Lough Neagh Livestock Ltd",
    "addressLine1": "4 Quay Road",
    "townOrCity": "Belfast",
    "postcode": "BT1 3LG",
    "countryCode": "GB-NIR",
    "phone": "+44 28 9000 0111",
    "email": "movements@lough-neagh.example.com",
    "type": "COMMERCIAL",
    "approvalNumber": "UK/BELF/T2/00104115"
  }'
```

## MongoDB

**Database:** `trade-imports-address-book` (override with `MONGO_DATABASE`)  
**Collections:** `addresses` and `transporters`

### Via Docker Compose or workspace stack

MongoDB is provided by compose / the workspace `database` profile on port **27017**.

### Locally installed MongoDB

Install [MongoDB](https://www.mongodb.com/docs/manual/tutorial/installation/) and start it:

```bash
sudo mongod --dbpath ~/mongodb-cdp
```

Set `MONGO_URI=mongodb://localhost:27017` when running the service.

### CDP environments

MongoDB credentials are supplied as environment variables by the CDP platform.

### Inspect MongoDB

```bash
mongosh
use trade-imports-address-book
db.addresses.find().pretty()
```

## Testing

Unit tests:

```bash
./mvnw test
```

Full build including integration tests (Testcontainers MongoDB — no mocks):

```bash
./mvnw clean verify
```

Integration tests cover CRUD, org scoping, soft delete, search, pagination, RFC 9457 error
shapes, and OpenAPI contract compliance (`ApiContractComplianceIT`).

## OpenAPI contract

The API surface is locked and tested on every `./mvnw verify`. `addresses.yml` is the whole
service's spec, addresses and transporters both:

| File | Role |
| --- | --- |
| [`docs/openapi/api-contract.locked.yaml`](docs/openapi/api-contract.locked.yaml) | Human-authored source of truth (paths, operationIds, 400 `anyOf` shapes, allowed values of enum properties, the `AddressRequest` and `TransporterRequest` required lists, the minimum number of `AddressRequest.roles`) |
| [`docs/openapi/addresses.yml`](docs/openapi/addresses.yml) | springdoc-generated spec for the whole service, addresses and transporters, committed for downstream consumers |

`ApiContractComplianceIT` fails the build if `addresses.yml` is stale against live `/v3/api-docs`,
or if paths, HTTP methods, operationIds, operation parameter names, component schema property
names, the allowed values of `roles` and the list's `role` and `searchRole` parameters, the
allowed values of `type` on `TransporterRequest`/`TransporterResponse` and of the list's `type`
and `searchType` parameters, the 400 `anyOf` shapes of create and update for both addresses and
transporters, the required list of `AddressRequest` or `TransporterRequest`, or the minimum
number of `AddressRequest.roles` diverge from the locked contract.

Regenerate the committed artifact after an intentional API change (no Testcontainers required):

```bash
./mvnw verify -Dopenapi.generate=true -Dit.test=OpenApiArtifactGeneratorIT
```

`ApiContractComplianceIT` still byte-checks the artifact on every full `./mvnw verify`.
The generator IT lives in the `openapi` package rather than `integration` so a nested
`@SpringBootApplication` does not shadow `Application`.

`/v3/api-docs` and Swagger UI are enabled only under the `local` profile
(see [application-local.yml](src/main/resources/application-local.yml)); they are disabled in the
default configuration.

## Soft delete (tombstones)

`DELETE /organisation/{orgId}/addresses/{address-id}` is a **soft delete**: the document stays in MongoDB,
its internal `status` flips to `DELETED`, and `modifiedAt` is bumped. The tombstone remains
fetchable by id with `deleted: true` on the wire.

- A **404** means unknown id or an id outside the caller's organisation — it is **not** a deletion
  signal. Outside prod it can also mean the address has expired (see below).
- Only a **200** response with `deleted: true` means the user deleted this address.
- Tombstones are excluded from list results.
- Deleting an already-deleted address is idempotent (**204**, no state change).

Why soft delete: a hard delete would make a deleted address look the same as an unknown one (both
404), so a consumer could never tell that an address had been deleted. An address or transporter id
owned by another organisation is reported exactly like an unknown id, so a 404 never reveals that
the record exists in another organisation.

In prod, addresses, transporters and their tombstones are retained indefinitely (~1 KB each).
The soft-delete and expiry rules above hold for transporters exactly as they do for addresses.

## Address expiry (non-prod only)

Outside prod, addresses are removed automatically a set number of days after they are created, so
test data does not build up. Two environment variables control this:

| Variable | Default | Effect |
|---|---|---|
| `ADDRESS_TTL_DAYS` | unset | Days after creation an address expires. When set, each new address gets an internal `expireAt` (not returned on the wire). Updates and deletes keep the original `expireAt`. Must be positive. |
| `ADDRESS_TTL_EXPIRY_ENABLED` | `false` | When `true`, the `address_expire_at_ttl` MongoDB TTL index is created at startup and MongoDB removes documents once `expireAt` has passed — active addresses and tombstones alike. |

Both default to the prod-safe value. Prod is protected by two independent safeguards:

- `expireAt` is only set when `ADDRESS_TTL_DAYS` is configured **and** `ENVIRONMENT` is not `prod`.
- The TTL index is only created when `ADDRESS_TTL_EXPIRY_ENABLED=true` **and** `ENVIRONMENT` is not
  `prod`.

`ENVIRONMENT` must not be blank — the service fails to start if it is.

## Indexes

The list read path is served by the `org_status_created` compound index on
`{ organisationId, status, createdAt }`. A lost index fails no functional test, so `AddressIndexIT`
pins it twice: by name and key order from `listIndexes`, and as the explain plan's choice. Datasets are one
user's address book today (tens to hundreds of rows), so a bounded scan is acceptable. Reassess any
future index against real collection size before adding it.

## Design notes

- Responses use the service's own `Problem` and `ValidationProblem` records rather than Spring's `ProblemDetail`, so no body carries `instance`. A request-scoped URI would carry path ids and let a cross-organisation 404 differ from an unknown-id 404.
- POST and PUT declare their 400 as `anyOf(ValidationProblem, Problem)`, not `oneOf`: a field-validation failure carries an `errors` map and every other 400 carries none.
- A validation failure is logged with the rejected field names only. The exception's message holds the rejected values, which can be personal data, so it is not logged. A malformed request body is logged with the exception's class only, for the same reason.
- Every log message is fixed text. The context goes in key-value pairs that `EcsEventEncoder` writes in the nested form CDP keeps: `event.reason`, `tenant.id` (the organisation, from `IdentityHeaderFilter` through the MDC) and `tenant.message` (a value no other field holds, such as the address or transporter ID, written `name value, name value`). A call to another system also carries `event.category`, `event.action`, `event.outcome` and `event.duration`, and `error.type` and `error.message` when it fails, and the request's completion line carries `http.response.status_code`. The method, path and trace ID ride on the MDC as `http.request.method`, `url.path` and `trace.id`. The build writes every line the tests log to `target/ecs-logs/`, and `.github/scripts` runs them through `@defra/cdp-log-pipeline` in the `Log check` job, so a field CDP would drop fails that job. The field choice for every service is in [the workspace's logging guide](https://github.com/DEFRA/trade-imports-workspace/blob/main/docs/best-practices/logging.md).
- `IdentityHeaderFilter` writes its own problem bodies, because `@RestControllerAdvice` does not handle exceptions thrown from servlet filters. It reads the path from `servletPath`, falling back to `requestURI` when a proxy or MockMvc leaves `servletPath` empty.
- springdoc resolves schemas through the application `ObjectMapper`. Otherwise swagger-core would use its own mapper and the generated document could drift from the camelCase wire.
- `AddressResponse` null-guards every required field, so a null is a server fault that fails loudly. `AddressRequest` has no null guards, so Bean Validation can report every missing field at once.
- `AddressRequest` carries `roles` as strings, checked by `@AddressRoleNames`, rather than binding the enum. An unknown enum constant would make Jackson throw before validation, which answers as a `bad-request` problem with no `errors` map and hides every other field error. A string component fails Bean Validation, so the `validation-error` problem names `roles` beside the other field errors. `@Pattern` would write the list a second time, and a constraint on each list element would key the error `roles[1]`.
- The role rule is a class-level constraint on `AddressRequest` (`@RolesHeldTogether`), so its refusal is keyed by `roles` beside the other field errors. It skips role names that are not roles; `@AddressRoleNames` reports those.
- `AddressMapper.updateEntity` assigns a new `roles` list (`CollectionMappingStrategy.TARGET_IMMUTABLE`). MapStruct's default clears and refills the stored list in place, which throws when that list is immutable.
- The `org_status_created` index was created while the collection was empty, so no later index build runs on a populated collection.
- An address's `expireAt` is counted from the moment of creation rather than from `createdAt`, which auditing only fills in during the save.
- The list is one composed query (`AddressListQuery`), not a fixed query per combination of search term, country code, roles and search roles. Each added filter would otherwise double the fixed queries, and each would repeat the organisation and status scope.
- A caller searches by role label through `searchRole`, naming the roles whose label contains the term, and the service matches stored roles. The labels are the caller's copy: the address book stores enum names and holds no labels, so matching a label here would make it a second owner of text in one language. A regular expression over the stored names would never match a label such as 'place of origin'.
- The list's filters travel as two records. `RequestedListFilters` holds them as the request supplied them, tidied: the search term trimmed, country codes trimmed without blanks, roles without repeats, and an absent filter empty rather than null. `ListCriteria` holds them as the query matches them: the roles to keep (empty keeps every address) and the matches the caller asked for, each a `Match` (`TextMatching`, `InCountries`, `HoldingAnyRole`). `AddressService` is the one place that turns the first into the second, so a field never holds a search term in one place and a pattern in another.
- A caller's groupings of roles, such as the INS address book's tabs, are the caller's: it sends the roles a tab shows as repeated `role` values.

## Build

- Surefire and Failsafe both run tests with `@{argLine} -javaagent:${org.mockito:mockito-core:jar}`. The `@{argLine}` late-binds JaCoCo's `-javaagent`, which `prepare-agent` sets after the plugin configuration is read. The `dependency-paths` execution of `dependency:properties` sets the Mockito jar's path, so Mockito loads as an agent at start-up instead of attaching itself, which a future JDK will refuse. JaCoCo's `report` runs at `verify`, after the integration tests, so the coverage Sonar reads includes them.
- The service makes no outbound HTTP call: it talks only to MongoDB, and writes metrics as EMF. So it reads no `HTTP_PROXY` and sets no JVM-wide proxy property or default `ProxySelector`, and `HttpProxyIT` fails if startup with `HTTP_PROXY` set changes either. A client added later sets the proxy on its own builder, as the other Java services' `ProxyConfig` does.

### Toolchain

- The Maven wrapper (`mvnw`, `.mvn/wrapper/maven-wrapper.properties`) is the Maven every build runs: CI, the Dockerfile, `docker/dev-run.sh` and the commands in this README. `distributionSha256Sum` is the SHA-256 of the Maven zip `distributionUrl` names, so the wrapper refuses a download that differs. Dependabot's `maven` ecosystem reads only `pom.xml`, so nothing moves the wrapper yet: a Maven upgrade changes `distributionUrl` and `distributionSha256Sum` together, by hand, with `./mvnw wrapper:wrapper -Dmaven=<version> -Dtype=only-script` and the new checksum. The `build-tools` Enforcer execution refuses a Maven older than 3.9.0 and a JDK older than `<java.version>`.
- The Java major is written in three places that cannot read each other: `.java-version`, which CI's `setup-java` and local version managers read; `<java.version>` in `pom.xml`, which Spring Boot turns into the compiler's `release`; and the `amazoncorretto` tag in the Dockerfile, because the CDP build action passes no build arguments. `JavaVersionPinsTest` fails when they name different majors.
- Every Dockerfile stage starts `FROM corretto`, a stage named once from a full `amazoncorretto` tag such as `25.0.5-alpine3.24`. Dependabot's `docker` ecosystem reads only a `FROM` line with a literal tag, so the tag cannot sit in an `ARG`.

### Dependencies

- `dependency:analyze-only` (execution `declared-dependencies`) runs before the tests and fails the build on a declared dependency nothing uses, or a used one the pom does not declare. A starter is an empty jar that only brings other libraries in, so the check always reports it unused: each starter the service runs on is listed by name in the ignore list, with springdoc's starter and devtools, which bring code in at run time. A starter added to the pom fails the build until it is listed too. The libraries those starters bring are ignored when used undeclared. A new library goes in the pom, and only goes in an ignore list when the same holds for it. It skips when `maven.test.skip` is set, because test-scope dependencies would then look unused.
- The `dependency-convergence` Enforcer execution fails the build when two paths bring different versions of one Jackson family. No BouncyCastle is on the classpath: it bans `bcprov-jdk18on` older than 1.87, which GHSA-9pwp-9qqc-pr26 and GHSA-qp49-qgx5-5m26 affect, and `bcprov-jdk15on`, so a library that brings one in fails the build.
- `maven-dependency-plugin.version` overrides the 3.8.1 Spring Boot 3.5 manages, because 3.8.1 cannot read Java 25 class files. The plugin element names the property in its `<version>`, so Dependabot sees it and moves it.
- Each version family takes its version from one property: `testcontainers.version`, `mapstruct.version`, `lombok.version` and `tomcat.version`.
- `tomcat.version` is Spring Boot's own property, set here to a newer patch on the line Boot 3.5 runs (Tomcat 10.1), because Boot's releases lag the fixes for advisories against it. Dependabot moves a property only when a dependency in this pom names it, so `dependencyManagement` declares `tomcat-embed-core` with `tomcat.version`; Boot's own management of the other Tomcat artifacts reads the same property. The workspace's `tomcat` dependency set keeps the override on its line, since Tomcat 11 needs Spring Boot 4. The service has no Netty, so it sets no `netty.version`. Moving to Spring Boot 4 removes the override.
- Publish submits the resolved Maven tree to GitHub's dependency graph, so Dependabot alerts cover transitive dependencies.

### Test container images

- Each image an integration test starts is named once, in `src/test/resources/containers/<name>.Dockerfile`, a single `FROM` line Dependabot's `docker` ecosystem moves. Tests read it with `ContainerImages.named("<name>")`, and the `containerImageFromDockerfile` Checkstyle rules refuse an image written in Java: a string passed to a container's constructor, `DockerImageName.parse` or `RemoteDockerImage`, and any string shaped like `owner/name:tag`, `owner/name@sha256:…` or `name:latest`, wherever it is. A bare official image such as `"mongo:7.0"` is not caught by shape, because `host:port` strings look the same. `ContainerImagesTest` fails on a missing tag, on `latest`, and on a tag that is only a major or a major and minor, such as `7.0`, because the image behind it changes with each patch release.
- Mongo runs the release the workspace stack's `mongo:7.0` pointed at when it was pinned, and `compose.yml` runs the same release. Dependabot moves the test image and `compose.yml` in one pull request.

### Default profile test

- `DefaultProfileIT` boots the service with no Spring profile, configured only through the variable names CDP sets (`MONGO_URI`, `TRUSTSTORE_CDP_ROOT_CA`, and those in the service's cdp-app-config file), so `application.yml` is what it reads, as on CDP. Every other integration test runs on the `integration-test` profile, which turns Mongo TLS off.
- Its Mongo requires TLS, with a certificate for `localhost` that `LocalhostTlsCertificate` makes with the JDK's `keytool` at test time, so no private key is kept in the repo. The certificate reaches the service as `TRUSTSTORE_CDP_ROOT_CA`, Base64-encoded PEM, as CDP passes its root certificate, so a Mongo client that stopped trusting `TrustStoreConfiguration`'s context fails the test.
- It sets `logging.config` to `logback-integration-test.xml`, as the `integration-test` profile does. Spring Boot configures Logback once for the whole test JVM, from whichever context starts first and until that context closes, so a context on another logging configuration changes the console format the other integration tests read.
- It sets `AWS_EMF_ENVIRONMENT` to `Local`, the EMF environment `EmfMeterRegistryIT` writes to. The EMF library resolves its environment once per JVM and keeps it, so a context that left it to be detected would send every later test's metrics to an agent that is not there.

## Licence

This code is licensed under the [Open Government Licence v3.0](https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/).
