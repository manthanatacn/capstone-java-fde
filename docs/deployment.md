# Deploying to AWS Elastic Beanstalk

One Beanstalk environment runs one process: the Spring Boot jar with the React build packaged inside it.
The browser loads the page and calls `/api` on the same origin, so there is no CORS setup and no second
host to configure. PostgreSQL runs on Amazon RDS.

```
browser ──HTTP──> Beanstalk (nginx :80 ──> java -jar :5000) ──JDBC──> RDS PostgreSQL
```

## How configuration works

Every setting is an environment variable. [`.env.example`](../.env.example) lists all of them.

| Where | How to set them |
|---|---|
| Your machine | Copy `.env.example` to `.env` and uncomment what you need. The API reads it on start-up. |
| Elastic Beanstalk | **Environment properties** (console) or `eb setenv`. Beanstalk passes them to the app as real environment variables. |
| Elastic Beanstalk, secrets | Optional: keep them in Secrets Manager or Parameter Store and reference them as **environment secrets** (see the end of this page). |

If the same name is set in two places, a real environment variable beats `.env`, and a value set in the
console or with `eb setenv` beats `deploy/beanstalk/.ebextensions`. Don't put a `.env` file into the
Beanstalk bundle; the bundle is stored in S3 and anyone with access to that bucket can read it.

## 1. Create the database (RDS)

1. RDS → Create database → PostgreSQL 16, Free tier or `db.t4g.micro`.
2. Initial database name: `healthdekho`. Choose a master user and password.
3. Note the endpoint, for example `healthdekho.abc123.ap-south-1.rds.amazonaws.com`.
4. After the Beanstalk environment exists (step 3), edit the RDS security group. Allow inbound
   port 5432 from the environment's EC2 security group.

The schema is created automatically on the first start (`schema.sql` is idempotent). Don't use the
"Database" option inside the Beanstalk wizard. It ties the database to the environment, and
terminating the environment deletes the database.

## 2. Build the bundle

With JDK 21, Maven and Node 20+.

Windows (PowerShell), from the repo root:

```powershell
powershell -ExecutionPolicy Bypass -File deploy\build-beanstalk.ps1
# -> backend\target\healthdekho-beanstalk.zip  (healthdekho.jar + Procfile + .ebextensions)
```

Linux, macOS or WSL:

```bash
./deploy/build-beanstalk.sh
# -> backend/target/healthdekho-beanstalk.zip
```

Don't zip the files by hand with Explorer or `Compress-Archive`: they can store paths with `\`,
and Beanstalk then ignores `.ebextensions`.

The script does not run the tests. Run `mvn test` and `npm test` before you release.

## 3. Create the environment

Elastic Beanstalk → Create environment:

| Setting | Value |
|---|---|
| Environment tier | Web server |
| Platform | Java, branch **Corretto 21 running on 64bit Amazon Linux 2023** |
| Application code | Upload `healthdekho-beanstalk.zip` |
| Presets | Single instance (enough for a demo) |
| Instance type | `t3.small` or larger (the JVM is tight on `t3.micro`) |

`SPRING_PROFILES_ACTIVE=prod` and `PORT=5000` come from `deploy/beanstalk/.ebextensions/01-app.config`.
You don't need to type them.

## CloudFront in front (app under `/c4`)

The bundle is built for the sub-path **`/c4`**: the web app is at `https://<distribution>.cloudfront.net/c4/`
and the API at `/c4/api`. `.ebextensions` sets `APP_BASE_PATH=/c4` and the health check to `/c4/`.
To use another path, change both `APP_BASE_PATH` there and when building (`$env:APP_BASE_PATH="/x"`).

CloudFront distribution, origin = the Beanstalk environment URL (HTTP), origin path empty:

| Behaviour | Allowed methods | Cache policy | Origin request policy |
|---|---|---|---|
| `/c4/api/*` (put first) | GET, HEAD, OPTIONS, PUT, POST, PATCH, DELETE | CachingDisabled | AllViewerExceptHostHeader |
| `/c4/*` | GET, HEAD | CachingOptimized | – |

After each deploy, invalidate `/c4/*`. Locally nothing changes: the app runs at `/`.

## 4. Set the environment properties

The database URL, username and password are **not** environment properties: the `prod` profile reads
them from the Secrets Manager secret named by `SECRET_NAME` (`spring.config.import=aws-secretsmanager:...`).
The environment's instance profile needs `secretsmanager:GetSecretValue` on that secret.

Configuration → Updates, monitoring and logging → **Environment properties**:

| Name | Value | Required |
|---|---|---|
| `SECRET_NAME` | `prod/capstone` (already set by `.ebextensions`) | yes |
| `AWS_REGION` | `ap-south-1` (already set by `.ebextensions`) | yes |
| `JWT_SECRET` | 32+ random characters (`openssl rand -base64 48`) | yes |
| `APP_SHARED_PASSWORD` | the one password every user signs in with (MVP: users have no passwords of their own) | yes |
| `STAFF_EMAILS` | comma-separated emails that sign in as operations staff, e.g. `ops.desk@example.com` | no |
| `AI_API_KEY` | your provider key | no (rule-based ranking without it) |
| `AI_BASE_URL`, `AI_MODEL`, `AI_COMPLETIONS_PATH` | see README, AI configuration | no |
| `AI_PROVIDER` | `bedrock-converse` to use Amazon Bedrock (default `openai`) | no |
| `AI_BEDROCK_REGION`, `AI_BEDROCK_MODEL` | Bedrock region (defaults to `AWS_REGION`) and a model or inference profile ID enabled there | with Bedrock |

With `AI_PROVIDER=bedrock-converse` no keys are needed on Beanstalk: the instance profile
(`aws-elasticbeanstalk-ec2-role`) needs `bedrock:InvokeModel` (and `bedrock:InvokeModelWithResponseStream`)
on the chosen model. If Bedrock rejects a call (missing permission, expired credentials, model not
enabled), customers still get rule-based recommendations and the log says why.

On every start the `prod` profile runs `schema.sql` and `data.sql` (both are safe to re-run), so the
sample customers in `data.sql` exist. Customers sign in with their email (for example `rahul@gmail.com`)
and `APP_SHARED_PASSWORD`; staff sign in with an email listed in `STAFF_EMAILS` and the same password.
Use an empty database: tables from an older version of the schema are not removed.

Or from the terminal, with the EB CLI:

```bash
eb setenv DB_URL=jdbc:postgresql://<rds-endpoint>:5432/healthdekho \
          DB_USERNAME=... DB_PASSWORD=... JWT_SECRET="$(openssl rand -base64 48)" \
          APP_SHARED_PASSWORD=... STAFF_EMAILS=ops.desk@example.com
```

Saving restarts the app. Open the environment URL and sign in.

## 5. Deploy a new version

Run `./deploy/build-beanstalk.sh` again and upload the new zip (Upload and deploy), or run `eb deploy`.
Environment properties stay as they are.

## Optional: secrets from Secrets Manager or Parameter Store

Beanstalk can read a value from Secrets Manager or SSM Parameter Store when an instance starts and
expose it as an environment variable. Your app sees an ordinary `DB_PASSWORD` or `JWT_SECRET`.

1. Store the value, for example the secret `healthdekho/jwt` or the SecureString parameter
   `/healthdekho/jwt-secret`.
2. Give the environment's instance profile (`aws-elasticbeanstalk-ec2-role` by default)
   `secretsmanager:GetSecretValue` or `ssm:GetParameter` on that ARN.
3. In Environment properties, add it as an **environment secret**: name `JWT_SECRET`, value the ARN.
   In configuration files the namespace is `aws:elasticbeanstalk:application:environmentsecrets`.

Values are read when instances start. After rotating a secret, restart the app servers to pick it up.

## When something goes wrong

| Symptom | Likely cause |
|---|---|
| 502 Bad Gateway | The app isn't listening on 5000, or it crashed on start. Check Logs → Request logs → `web.stdout.log`. |
| `JWT secret must be at least 32 characters` | `JWT_SECRET` is missing or too short. |
| `Connection refused` / timeout to the database | The RDS security group doesn't allow the Beanstalk instances, or `DB_URL` is wrong. |
| App stops at start-up: `Could not resolve placeholder 'APP_SHARED_PASSWORD'` | Add `APP_SHARED_PASSWORD` to the environment properties. |
| Sign-in fails with every account | Wrong `APP_SHARED_PASSWORD`, or the email is not in `customers` / `STAFF_EMAILS`. |
| `Schema-validation: missing table` / wrong column type | The database still has the old schema. Point the app at an empty database. |
