param([string]$Maven = 'mvn')

$ErrorActionPreference = 'Stop'
if ($env:SPRING_DATASOURCE_URL -notmatch '^jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/jncrypt_run_[a-z0-9_]+[?]') {
    throw 'Set SPRING_DATASOURCE_URL to a disposable local jncrypt_run_* MySQL schema.'
}

function Invoke-Maven {
    & $Maven -B -ntp @args
    if ($LASTEXITCODE) { throw "Maven failed: $LASTEXITCODE" }
}

Push-Location $PSScriptRoot
$previousOptions = $env:JAVA_TOOL_OPTIONS
$previousInit = $env:SPRING_SQL_INIT_MODE
try {
    Invoke-Maven clean
    $version = '0.8.13'
    $output = "$PSScriptRoot/target/coverage"
    foreach ($artifact in 'agent:runtime','cli:nodeps') {
        $component, $classifier = $artifact.Split(':')
        Invoke-Maven -N dependency:copy "-Dartifact=org.jacoco:org.jacoco.$component`:$version`:jar:$classifier" "-DoutputDirectory=$output"
    }
    $run = [guid]::NewGuid().ToString('N')
    $data = "$output/$run.exec"
    $agent = "$output/org.jacoco.agent-$version-runtime.jar"
    $env:JAVA_TOOL_OPTIONS = "$previousOptions `"-javaagent:$agent=destfile=$data,includes=com.aoizz.jncrypt.*`""
    $env:SPRING_SQL_INIT_MODE = 'always'
    Invoke-Maven test
    $env:JAVA_TOOL_OPTIONS = $previousOptions
    java -jar "$output/org.jacoco.cli-$version-nodeps.jar" report $data `
        --classfiles jncrypt-core/target/classes --classfiles jncrypt-spring-boot-starter/target/classes `
        --sourcefiles jncrypt-core/src/main/java --sourcefiles jncrypt-spring-boot-starter/src/main/java `
        --csv "$output/summary.csv" --html "$output/html"
    if ($LASTEXITCODE) { throw 'JaCoCo report failed' }
    $rows = Import-Csv "$output/summary.csv"
    $minimum = [ordered]@{ LINE = 95; BRANCH = 85 }
    foreach ($metric in $minimum.Keys) {
        $covered = ($rows | Measure-Object -Sum "$($metric)_COVERED").Sum
        $total = $covered + ($rows | Measure-Object -Sum "$($metric)_MISSED").Sum
        if (!$total) { throw "No $metric data" }
        Write-Host ("{0}: {1}/{2} ({3:P2})" -f $metric, $covered, $total, ($covered / $total))
        if (100 * $covered -lt $minimum[$metric] * $total) { throw "$metric coverage below $($minimum[$metric])%" }
    }
} finally {
    $env:JAVA_TOOL_OPTIONS = $previousOptions
    $env:SPRING_SQL_INIT_MODE = $previousInit
    Pop-Location
}
