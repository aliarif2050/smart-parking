# Smart City Online Parking and Management System

Course: Software Construction, BESE-30 (Fall 2026)

## Prerequisites

- **JDK 21** (assertions enabled via `-ea`)
- **PostgreSQL 17/18** for production/manual checks (tests and `demo` profile use H2 in PostgreSQL mode out of the box)
- **Node 22.12+ / 24** (only needed for frontend development)

## Running M0 (`demo` profile)

> **Windows path note:** If `mvnw.cmd` has trouble with `&` in your `%USERPROFILE%`, set `MAVEN_USER_HOME=C:\dev\.m2` before running `mvnw.cmd`.

From `C:\dev\smart-parking\backend`:

```powershell
.\mvnw.cmd clean verify
```

Run the application with assertions enabled (`-ea`):

```powershell
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=demo
```

Or package and run the jar directly:

```powershell
.\mvnw.cmd clean package
java -ea -jar target/smart-parking-0.0.1-SNAPSHOT.jar --spring.profiles.active=demo
```

## Demo Accounts (`demo` profile only)

Demo accounts are seeded **only** when the `demo` Spring profile is active:

| Role | Email | Password |
|---|---|---|
| `DRIVER` | `driver@smartparking.local` | `Driver123!` |
| `GUARD` | `guard@smartparking.local` | `Guard123!` |
| `ADMIN` | `admin@smartparking.local` | `Admin123!` |

For PostgreSQL runs, set `DB_URL`, `DB_USER`, and `DB_PASSWORD` and run with `--spring.profiles.active=postgres`.
