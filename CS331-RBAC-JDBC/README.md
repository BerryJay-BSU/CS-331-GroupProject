# C-Smooth LLC RBAC database draft

The current code handles accounts, custom roles, permission assignments, and two
editable text pages: General information and Staff notes. Every page requires
authentication. Each page has separate view and edit permissions.

## Files to review

| File | Responsibility |
| --- | --- |
| DatabaseConnection.java | Opens JDBC connections using environment settings. |
| RbacManager.java | Reads and writes accounts, roles, permissions, and authorized text resources. |
| RbacManagerDriver.java | Console commands for reviewing and testing the database methods. |
| schema.sql | Creates the five application tables and migration history in cs331_rbac. |
| dump.sql | Inserts fictional accounts, starting roles, and management permissions. |
| resources_migration.sql | Adds the two pages and resource permissions to an existing or newly seeded database. |

## Local website with a database on Onyx

The browser and Java web backend run on the presenting laptop. Java opens a
connection to local port 13306, which an SSH tunnel forwards to the MySQL sandbox
on Onyx. The website's HTTP port is separate from this database port.

| Component | Runs on |
| --- | --- |
| Browser and HTML interface | Laptop |
| Java HTTP server and JDBC methods | Laptop |
| SSH tunnel client | Laptop |
| MySQL sandbox and saved data | Onyx |

For the demo, the laptop needs connectivity to Onyx, the SSH tunnel must stay open,
and the MySQL sandbox must be running. Test campus network/VPN access before class.
SSH supplies encrypted transport to Onyx. The prototype's separate password-storage
limitations still apply. OpenSSH's `-L` forwarding is documented in the
[official manual](https://man.openbsd.org/ssh.1).

## 1. Create the RBAC schema on Onyx

For a fresh database, copy `schema.sql`, `dump.sql`, and `resources_migration.sql`
onto Onyx, then enter the directory containing your
MySQL sandbox's `use` script. With that sandbox running, execute:

```bash
./use < /path/to/schema.sql
./use cs331_rbac < /path/to/dump.sql
./use cs331_rbac < /path/to/resources_migration.sql
```

Replace the paths with the actual uploaded files. The schema creates a dedicated
database named `cs331_rbac`. 
Import `dump.sql` once into a fresh schema. Existing data is preserved on later
application runs. Reimporting the dummy data produces a duplicate-key error.
Run these imports in batch mode as shown, and omit the MySQL client's `--force`
option so a seed error stops the import and the transaction can roll back.

## 2. Open the SSH tunnel from the laptop

In a laptop terminal, replace the two uppercase placeholders and run:

```bash
ssh -N -o ExitOnForwardFailure=yes \
  -L 127.0.0.1:13306:127.0.0.1:YOUR_SANDBOX_PORT \
  YOUR_ONYX_USERNAME@onyx.boisestate.edu
```

Use the sandbox's actual database port. Keep this terminal open while Java runs.
If port 13306 is already in use, choose another laptop port and update the JDBC
URL to match. Each teammate running Java on their own laptop opens their own
tunnel to the shared sandbox. They then see the same saved database records.

## 3. Compile and run the console driver on the laptop

Place the Connector/J JAR in a `lib` directory:

```bash
mkdir -p lib
scp YOUR_ONYX_USERNAME@onyx.boisestate.edu:/opt/mysql/mysql-connector-j-9.4.0.jar lib/
```

In a second laptop terminal inside this project, configure the MySQL account and
run Java. These bash commands also work with the usual macOS classpath separator:

```bash
export CS331_DB_URL='jdbc:mysql://127.0.0.1:13306/cs331_rbac'
export CS331_DB_USER='msandbox'
export CS331_DB_PASSWORD='YOUR_SANDBOX_PASSWORD'
javac --release 17 *.java
java -cp '.:lib/mysql-connector-j-9.4.0.jar' RbacManagerDriver
```

The MySQL username/password belong to the sandbox. The application login accounts
listed below are records inside that database. SSH uses your Onyx login.

To run the console driver directly on Onyx instead, use the sandbox's actual
localhost port in `CS331_DB_URL` and put `/opt/mysql/mysql-connector-j-9.4.0.jar`
on the Java classpath.

## Dummy accounts and the first administrator

| Username | Fictional password | Starting role |
| --- | --- | --- |
| admin_demo | AdminDemo331! | Admin |
| developer_demo | DeveloperDemo331! | Developer |
| user_demo | UserDemo331! | User |

`dump.sql` establishes the first administrator. Additional accounts are created
through the manager's authorized methods. Each user currently has one role.
Each role can combine any number of permissions from the permission catalog.

| Starting permission | Capability |
| --- | --- |
| users.manage | Create accounts, list accounts, assign roles, and load the role dropdown. |
| roles.manage | Create roles, edit role permissions, and load the role/permission selectors. |

Admin starts with both management capabilities. Both are powerful administrative
permissions that can be used to grant other users administrative access.

The resource migration adds the following ordinary view/edit permissions:

| Permission | Protected action |
| --- | --- |
| general.view | View General information |
| general.edit | Edit General information, also requiring general.view |
| staff.view | View Staff notes |
| staff.edit | Edit Staff notes, also requiring staff.view |

Admin and Developer receive all four resource permissions. User receives
`general.view`. An account assigned to the User role, including your test account
if you reassigned it there, will now see that permission instead of an empty set.
Custom roles receive only the permissions you explicitly assign to them.

Each Resource record stores ID, Title, Content, ViewPermission, and EditPermission.
Title and permission requirements are setup data. The edit operation changes its
plain-text Content. The console accepts one line at a time, and the Java method
can accept multi-line strings from the future web backend.

## Console walkthrough

Type `help` to list commands. Each write command prompts for its inputs.

1. Type `login`, then enter the seeded admin username and password.
2. Use `users`, `roles`, and `permission-catalog` to examine the tables through JDBC.
3. Use `create-role`, enter a custom name, and enter permission codes separated by
   commas. A blank selection creates a role with no permissions.
4. Use `create-user` and supply the new role's returned ID.
5. Type `logout`, then sign in as that new user. Use `whoami` and `permissions` to
   examine the assignment. An empty role receives `Access denied.` on `users`.
6. Return to the admin login. `edit-role-permissions` replaces a role's selected
   permission set. `assign-role` changes an account's assigned role.
7. Sign back in as the affected user and verify the new access. The Java methods
   reload permissions on every protected operation, including calls made while
   a user stays signed in.
8. Type `exit`. Restart the driver and confirm saved changes remain.

For role IDs, use the values returned by the database. Generated IDs can contain
gaps after an insert fails or rolls back.

## Resource walkthrough

1. Sign in as `user_demo` and run `resources`. Expect only General information.
2. Run `view-resource` and supply that page's returned ID. Its text should display.
3. Run `edit-resource`, supply the same ID, and enter replacement text. Expect
   `Access denied.` and the original content when you view the page again.
4. Sign in as `developer_demo`. `resources` should list both pages. View and edit
   each page, then view it again to confirm the stored change. You can use this
   login to obtain the Staff notes ID for a later direct-access denial test.
5. Sign in as `user_demo` and request the Staff notes ID directly with
   `view-resource`. Expect `Access denied.`. The manager also denies edits to it.
6. As admin, create a custom role named GeneralEditor with
   `general.view,general.edit`. Create a fictional account assigned to it.
7. That account should be able to edit General information, receive a denial
   for Staff notes, and receive a denial for the `users` management command.
8. Revoke `general.edit` using `edit-role-permissions`. Leave `general.view`.
   The affected account can still read General information and loses edit access
   on its next operation. A second console driver can make this check while
   that account stays signed in in the first console.
9. Restart Java and verify the edited text and role changes persist.

Resource IDs come from `resources`; use those displayed IDs. An unknown or
inaccessible resource ID produces the same access-denied response. Saving identical
content still requires both permissions. Failed edits roll back without changing
the stored page. Simultaneous authorized edits are serialized, with the last
successful edit determining the stored content.

## Connecting the methods to the future web backend

The manager returns Java records and collections instead of printing query
results. A login handler can call `authenticate(username, password)` and, on
success, put the returned user's ID into its server-side session.

For later requests, obtain `actorId` from that session and pass it to methods such
as `createUser`, `createRole`, and `assignRole`. The manager checks the actor's
current database permissions. Keep the target account ID being edited separate
from the actor's session ID.

```java
try (RbacManager manager = new RbacManager()) {
  List<RbacManager.Resource> pages = manager.listResources(actorId);
  // For an individual page, use getResource(actorId, resourceId).
  // To save text, use updateResource(actorId, resourceId, newContent).
  // The HTTP handler turns the returned records into its response.
}
```

Create one manager per HTTP request and close it with try-with-resources. Each
manager owns one connection and is intended for one request at a time. The plain
Java files currently retain the original project's default package. Their package
declarations can be aligned with the teammate's web backend once it is available.

Handle `RbacManager.AccessDeniedException` with an access-denied response and
`SQLException` with a database-error response. The web backend owns HTTP sessions,
logout, and the planned `log.txt` accounting. The console driver supplies a basic
sign-in/sign-out flow for testing the database.

## Scope and pending integration

Passwords remain fictional plaintext values, as agreed for the prototype. A
production version needs dedicated password hashing and appropriate web/session
security. The current code authorizes operations by permission codes rather than
requiring a role name such as Admin. Resource reads filter by the assigned role's
view permission. Updates check both required permissions in a transaction before
changing content. The web backend should obtain actorId from its authenticated
session and render the returned content as text.

The final web framework, account-management screens, resource pages, HTTP session
handling, and audit-log wiring are integration work.

Use the seeded admin for account setup, and use separate demo accounts when
changing permissions. Removing an account's own management permissions takes away
its ability to perform those administrative operations.
