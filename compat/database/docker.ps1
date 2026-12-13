param(
    [ValidateSet('POSTGRESQL','ORACLE','DM8','OPENGAUSS','OCEANBASE','TIDB','POLARDB','CLICKHOUSE','DORIS','STARROCKS')]
    [string[]]$Database = @('TIDB','ORACLE','DM8','OPENGAUSS','OCEANBASE','POLARDB','CLICKHOUSE','DORIS','STARROCKS')
)

$ErrorActionPreference = 'Stop'
$mysql = 'com/mysql/mysql-connector-j/8.4.0/mysql-connector-j-8.4.0.jar'
$profiles = @{
    POSTGRESQL = @('postgres:17-alpine',5432,'jncrypt','org.postgresql.Driver','org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar')
    TIDB = @('pingcap/tidb:v8.5.0',4000,'root','com.mysql.cj.jdbc.Driver',$mysql)
    OCEANBASE = @('oceanbase/oceanbase-ce@sha256:eaa2c3b3513fa21e4a658f197c1deb93c9d6b6eb742cfa5ef0f085f82b9cec54',2881,'root@test','com.mysql.cj.jdbc.Driver',$mysql)
    DORIS = @('apache/doris:all-in-one-4.1.5',9030,'root','com.mysql.cj.jdbc.Driver',$mysql)
    STARROCKS = @('starrocks/allin1-ubuntu:3.3-latest',9030,'root','com.mysql.cj.jdbc.Driver',$mysql)
    CLICKHOUSE = @('clickhouse/clickhouse-server:24.8',8123,'default','com.clickhouse.jdbc.ClickHouseDriver','com/clickhouse/clickhouse-jdbc/0.8.6/clickhouse-jdbc-0.8.6-all.jar')
    ORACLE = @('gvenzl/oracle-free:23-slim-faststart',1521,'jncrypt','oracle.jdbc.OracleDriver','com/oracle/database/jdbc/ojdbc11/23.6.0.24.10/ojdbc11-23.6.0.24.10.jar')
    DM8 = @('dm8_single:dm8_20241022_rev244896_x86_rh6_64',5236,'SYSDBA','dm.jdbc.driver.DmDriver','com/dameng/DmJdbcDriver18/8.1.3.140/DmJdbcDriver18-8.1.3.140.jar')
    OPENGAUSS = @('enmotech/opengauss:5.0.0',5432,'gaussdb','org.postgresql.Driver','org/opengauss/opengauss-jdbc/5.0.0/opengauss-jdbc-5.0.0.jar')
    POLARDB = @('polardb/polardb_pg_local_instance:17.12.1.0',5432,'jncrypt','org.postgresql.Driver','org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar')
}

function Resolve-Jar($artifact) {
    $path = "$PSScriptRoot/target/$(Split-Path $artifact -Leaf)"
    if (!(Test-Path $path)) {
        Invoke-WebRequest "https://repo.maven.apache.org/maven2/$artifact" -OutFile "$path.part" -TimeoutSec 120
        Move-Item "$path.part" $path
    }
    return $path
}

function Invoke-Probe($kind) {
    $image, $port, $env:JNC_USER, $driver, $artifact = $profiles[$kind]
    $classpath = Resolve-Jar $artifact
    $secret = 'Jn@' + [guid]::NewGuid().ToString('N').Substring(0,16) + '9'
    $env:JNC_PASSWORD = $secret
    $options = switch ($kind) {
        'POSTGRESQL' { '-e', 'POSTGRES_USER=jncrypt', '-e', "POSTGRES_PASSWORD=$secret" }
        'CLICKHOUSE' {
            $classpath += [IO.Path]::PathSeparator + (Resolve-Jar 'org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar')
            '-e', "CLICKHOUSE_PASSWORD=$secret"
        }
        'ORACLE' { $env:JNC_PASSWORD = $secret = $secret.Replace('@','_'); '-e', "ORACLE_PASSWORD=$secret", '-e', 'APP_USER=jncrypt', '-e', "APP_USER_PASSWORD=$secret" }
        'DM8' { $env:JNC_PASSWORD = $secret = $secret.Replace('@','_'); '-e', "SYSDBA_PWD=$secret", '-e', 'UNICODE_FLAG=1', '-e', 'PAGE_SIZE=16' }
        'OPENGAUSS' { '--shm-size=1g', '--cap-add=SYS_NICE', '-e', "GS_PASSWORD=$secret" }
        'POLARDB' { '-e', "POSTGRES_PASSWORD=$secret" }
        'OCEANBASE' { '-e', 'MODE=mini', '-e', "OB_TENANT_PASSWORD=$secret" }
        default { $env:JNC_PASSWORD = '' }
    }
    $container = docker run -d -p "127.0.0.1::$port" @options $image
    if ($LASTEXITCODE) { throw "Cannot start $image" }
    try {
        $address = docker port $container "$port/tcp"
        $env:JNC_URL = switch ($kind) {
            'POSTGRESQL' { "jdbc:postgresql://$address/jncrypt" }
            'ORACLE' { "jdbc:oracle:thin:@//$address/FREEPDB1" }
            'CLICKHOUSE' { "jdbc:clickhouse://$address/default" }
            'DM8' { "jdbc:dm://$address" }
            'OPENGAUSS' { "jdbc:postgresql://$address/postgres" }
            'POLARDB' { "jdbc:postgresql://$address/jncrypt" }
            default { "jdbc:mysql://$address/test?useSSL=false&allowPublicKeyRetrieval=true&useServerPrepStmts=false" }
        }
        $deadline = (Get-Date).AddMinutes(6)
        do {
            Start-Sleep 3
            if ((docker inspect --format '{{.State.Running}}' $container) -ne 'true') { throw 'Container exited' }
            $logs = docker logs --tail 200 $container 2>&1 | Out-String
            $ready = switch ($kind) {
                'POSTGRESQL' { $logs -match 'init process complete' }
                'ORACLE' { $logs -match 'DATABASE IS READY TO USE' }
                'DM8' { $logs -match 'SYSTEM IS READY' }
                'OPENGAUSS' { $logs -match 'init process complete' }
                'OCEANBASE' { $logs -match 'boot success' }
                'POLARDB' { $logs -match 'server started' }
                'STARROCKS' { $logs -match 'Enjoy the journey' }
                'DORIS' { $logs -match 'audit_log|heartbeat.*alive' }
                default { $true }
            }
        } until ($ready -or (Get-Date) -gt $deadline)
        if (!$ready) { throw 'Startup timed out' }
        Start-Sleep 6
        if ($kind -in 'DORIS','STARROCKS') {
            docker exec $container mysql --host=127.0.0.1 --port=9030 --user=root --execute='create database if not exists test'
            if ($LASTEXITCODE) { throw 'Database creation failed' }
        }
        if ($kind -eq 'POLARDB') {
            docker exec $container psql -v ON_ERROR_STOP=1 -c "CREATE ROLE jncrypt LOGIN PASSWORD '$secret'" -c 'CREATE DATABASE jncrypt OWNER jncrypt'
            if ($LASTEXITCODE) { throw 'Role creation failed' }
        }
        & "$PSScriptRoot/check.ps1" $kind $driver $classpath
    } finally {
        docker rm -fv $container | Out-Null
    }
}

New-Item -ItemType Directory -Force "$PSScriptRoot/target" | Out-Null
$previous = $env:JNC_URL, $env:JNC_USER, $env:JNC_PASSWORD
$failures = @()
try {
    foreach ($kind in $Database) {
        try { Invoke-Probe $kind } catch { Write-Warning "$kind : $_"; $failures += $kind }
    }
} finally {
    $env:JNC_URL, $env:JNC_USER, $env:JNC_PASSWORD = $previous
}
if ($failures.Count) { throw "Failed: $failures" }
