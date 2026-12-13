param(
    [Parameter(Mandatory)][ValidateSet('POSTGRESQL','ORACLE','SQLSERVER','DB2','DM8','KINGBASE','OPENGAUSS','OCEANBASE','TIDB','GAUSSDB','POLARDB','CLICKHOUSE','DORIS','STARROCKS')][string]$Database,
    [Parameter(Mandatory)][string]$Driver,
    [Parameter(Mandatory)][string]$DriverClasspath,
    [string]$Repository = "$HOME/.m2/repository"
)

$ErrorActionPreference = 'Stop'
if (!$env:JNC_URL -or !$env:JNC_USER) { throw 'Set JNC_URL, JNC_USER and optionally JNC_PASSWORD' }
$root = Resolve-Path "$PSScriptRoot/../.."
$output = "$PSScriptRoot/target"
$dependencies = @(
    "$root/jncrypt-core/target/classes",
    "$Repository/org/mybatis/mybatis/3.5.19/mybatis-3.5.19.jar",
    "$Repository/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar",
    $output
) -join [IO.Path]::PathSeparator
$entity = "$PSScriptRoot/../shared/src/test/java/com/aoizz/jncrypt/compat/CompatUser.java"
javac -encoding UTF-8 -cp $dependencies -d $output $entity "$PSScriptRoot/DatabaseCheck.java"
if ($LASTEXITCODE) { throw 'Compile failed. Build jncrypt-core and resolve the matrix dependencies first.' }
$classpath = $dependencies + [IO.Path]::PathSeparator + $DriverClasspath
java -cp $classpath com.aoizz.jncrypt.compat.DatabaseCheck $Database.ToUpperInvariant() $Driver
if ($LASTEXITCODE) { throw "Database check failed: $Database" }
