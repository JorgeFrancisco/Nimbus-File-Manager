<#
.SYNOPSIS
Runs the Maven build inside the Linux VM where Podman lives, against a copy of this working tree.

.DESCRIPTION
Some development machines keep Hyper-V off for VirtualBox, and then no container engine runs on
Windows itself. The VM is shared with other projects, so nothing here changes it: the script ships
the files git would see (tracked and untracked, ignored ones left out) to a folder in the VM
user's home, runs the build there with a JDK kept beside it, removes the containers the suite
leaves behind, and brings the reports back to target/vm.

Inside the VM the build picks the container-podman-unix profile on its own, the rootless setup
that profile describes.

.PARAMETER VmHost
The ssh host of the VM, as ~/.ssh/config names it.

.PARAMETER Goals
The Maven goals to run.

.PARAMETER MavenArgs
Further Maven arguments, such as -Dtest=SomeIntegrationTest.

.PARAMETER Parallelism
How many test classes run at once. Zero keeps the project's own setting
(src/test/resources/junit-platform.properties); a VM with little memory to spare wants fewer.

.EXAMPLE
scripts\test-in-vm.ps1

.EXAMPLE
scripts\test-in-vm.ps1 -Goals test -MavenArgs '-Dtest=CatalogBackupIntegrationTest' -Parallelism 2
#>
param(
	[string]$VmHost = 'poc-vm',
	[string[]]$Goals = @('clean', 'test'),
	[string[]]$MavenArgs = @(),
	[int]$Parallelism = 0
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$remoteDir = 'nimbus-file-manager'
$remoteJdk = '$HOME/.local/share/nimbus/jdk-25'
# ffmpeg/bin and postgresql/bin, the layout the application keeps on Windows. Without them the media
# and backup tests skip themselves, and rules/testes.md does not accept a coverage measured that way.
$remoteTools = '$HOME/.local/share/nimbus/tools'

# Windows' own tar: the one Git for Windows puts on PATH reads a drive letter as a remote host.
$tar = Join-Path $env:SystemRoot 'System32\tar.exe'

function ConvertTo-BashWord([string]$word) {
	"'" + $word.Replace("'", "'\''") + "'"
}

# Tracked files deleted in the working tree are still listed by git, and tar would stop on them.
# A name with an accent would otherwise arrive octal-escaped by git and mis-decoded by the console.
[Console]::OutputEncoding = New-Object Text.UTF8Encoding $false
$files = git -C $root -c core.quotePath=false ls-files --cached --others --exclude-standard |
		Where-Object { Test-Path -LiteralPath (Join-Path $root $_) -PathType Leaf }
$list = Join-Path $env:TEMP 'nimbus-test-in-vm.txt'
[IO.File]::WriteAllLines($list, [string[]]$files, (New-Object Text.UTF8Encoding $false))

# From here on only native commands run, and they are judged by their exit codes. Windows
# PowerShell turns every line a native command writes to stderr into an error record once its
# output is redirected, so Stop would end the build at Maven's first warning.
$ErrorActionPreference = 'Continue'

Write-Host "Copying $($files.Count) files to ${VmHost}:~/$remoteDir"
$unpack = "rm -rf ~/$remoteDir && mkdir -p ~/$remoteDir && tar -xf - -C ~/$remoteDir"
# cmd, not PowerShell, carries the archive: Windows PowerShell re-encodes what flows through a pipe.
cmd /c "`"$tar`" -cf - -C `"$root`" -T `"$list`" | ssh $VmHost `"$unpack`""
if ($LASTEXITCODE -ne 0) {
	throw "Copying the working tree to $VmHost failed ($LASTEXITCODE)"
}

$mavenWords = @($Goals) + @($MavenArgs)
if ($Parallelism -gt 0) {
	$mavenWords += '-Djunit.jupiter.execution.parallel.config.strategy=fixed'
	$mavenWords += "-Djunit.jupiter.execution.parallel.config.fixed.parallelism=$Parallelism"
}
# Quoted word by word; the tools folder goes unquoted, since only the remote shell can expand $HOME.
$maven = (($mavenWords | ForEach-Object { ConvertTo-BashWord $_ }) -join ' ') +
		" -Dnimbus-file-manager.tools=$remoteTools"

# The suite's containers all carry the nimbus-it- prefix; without Ryuk, this is what removes them.
$build = @(
	"cd ~/$remoteDir",
	"export JAVA_HOME=$remoteJdk PATH=${remoteJdk}/bin:`$PATH",
	'chmod +x mvnw',
	"./mvnw -B $maven; rc=`$?",
	'podman ps -aq --filter name=nimbus-it- | xargs -r podman rm -f > /dev/null',
	'exit $rc'
) -join '; '

ssh -o ServerAliveInterval=30 $VmHost $build
$buildExit = $LASTEXITCODE

$reports = Join-Path $root 'target\vm'
if (Test-Path $reports) {
	Remove-Item -Recurse -Force $reports
}
New-Item -ItemType Directory -Force $reports | Out-Null
$pack = "cd ~/$remoteDir && set -- `$(ls -d target/surefire-reports target/site/jacoco 2>/dev/null) " +
		"&& [ `$# -gt 0 ] && tar -cf - `$@"
cmd /c "ssh $VmHost `"$pack`" | `"$tar`" -xf - --strip-components 1 -C `"$reports`""
Write-Host "Reports: $reports"

exit $buildExit