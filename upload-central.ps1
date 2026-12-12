param([switch]$Upload)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$project = 'target/central-check/pom.xml'
$pom = [xml](Get-Content $project -Raw)
$profile = $pom.project.profiles.profile | Where-Object id -eq 'release'
$plugin = $profile.build.plugins.plugin | Where-Object artifactId -eq 'central-publishing-maven-plugin'
if ($pom.project.groupId -ne 'com.aoizz' -or $pom.project.artifactId -ne 'jncrypt' -or
    $pom.project.version -ne '0.1.0' -or $plugin.configuration.autoPublish -ne 'false' -or
    $plugin.configuration.waitUntil -ne 'VALIDATED' -or $plugin.configuration.publishingServerId -ne 'central-portal') {
    throw 'Unexpected project or publishing settings. No upload.'
}
$maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
if (!$maven) {
    $maven = Get-ChildItem "$HOME/.m2/wrapper/dists" -Filter mvn.cmd -Recurse | Select-Object -First 1 -ExpandProperty FullName
}
if (!$maven) { throw 'Maven not found' }
$env:Path = "C:/Program Files/Git/usr/bin;" + $env:Path
$key = '92433C456E901FD4D1C89D01D4DEBD90C9B911C6'
$env:MAVEN_ARGS = $null
$options = @('-ntp','-s','central-settings.xml','-f',$project,'-Prelease','-pl',
    'jncrypt-core,jncrypt-spring-boot-starter','-am',"-Dgpg.keyname=$key",'-Dmaven.install.skip=true',
    '-DautoPublish=false','-DwaitUntil=VALIDATED',"-DskipUpload=$((!$Upload).ToString().ToLowerInvariant())")
$env:CENTRAL_USERNAME = $env:CENTRAL_PASSWORD = $null
try {
    if ($Upload) {
        Add-Type -AssemblyName PresentationFramework
        $window = [Windows.Markup.XamlReader]::Parse(@'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation" Title="Jncrypt 0.1.0 · Maven Central" Width="450" SizeToContent="Height" WindowStartupLocation="CenterScreen" ResizeMode="NoResize" Topmost="True">
  <StackPanel Margin="20">
    <TextBlock Text="仅上传到 central.sonatype.com 校验，不正式发布。" FontSize="16"/>
    <TextBlock Text="请填写 Central User Token 的两项值，不是登录密码。" Margin="0,8,0,16"/>
    <TextBlock Text="Token Username"/>
    <PasswordBox Name="Username" Padding="6" Margin="0,4,0,12"/>
    <TextBlock Text="Token Password"/>
    <PasswordBox Name="Password" Padding="6" Margin="0,4,0,16"/>
    <StackPanel Orientation="Horizontal" HorizontalAlignment="Right">
      <Button IsCancel="True" Padding="14,6" Margin="0,0,10,0">取消</Button>
      <Button Name="Submit" Padding="14,6">上传并校验</Button>
    </StackPanel>
  </StackPanel>
</Window>
'@)
        $user = $window.FindName('Username')
        $password = $window.FindName('Password')
        $window.FindName('Submit').Add_Click({
            if ($user.SecurePassword.Length -and $password.SecurePassword.Length) { $window.DialogResult = $true }
        })
        if ($window.ShowDialog() -ne $true) { Write-Output 'Cancelled before upload'; return }
        $env:CENTRAL_USERNAME = $user.Password.Trim()
        $env:CENTRAL_PASSWORD = $password.Password.Trim()
        $user.Clear()
        $password.Clear()
        if (!$env:CENTRAL_USERNAME -or !$env:CENTRAL_PASSWORD) { throw 'Empty token' }
        $options += '-DskipTests'
    }
    & $maven @options deploy 2>&1 | ForEach-Object {
        $line = $_.ToString()
        if (!$Upload -and $line.StartsWith('[ERROR]')) { Write-Output $line }
        if ($line -match '(?i)deployment[ :]+([a-f0-9-]{36})') { Write-Output "Deployment: $($Matches[1])" }
        if ($line -match '(?i)BUILD SUCCESS|BUILD FAILURE|Skipping the upload|401 Unauthorized|403 Forbidden|VALIDATION FAILED|Tests run: [0-9]+, Failures: 0, Errors: 0, Skipped: 0$') {
            Write-Output $Matches[0]
        }
    }
    if ($LASTEXITCODE) { throw 'Build or upload failed. Check Central Portal before retrying.' }
    if ($Upload) { Write-Output 'Maven completed. Manual publication required.' }
} finally {
    $env:CENTRAL_USERNAME = $env:CENTRAL_PASSWORD = $null
}
