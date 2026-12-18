#Requires -Version 7.4
# Copyright 2026 Kingsrook, LLC
# SPDX-License-Identifier: Apache-2.0

<# .SYNOPSIS Verify a local Print Agent Core checkout against this QBit without using any printer or installed service. #>
[CmdletBinding()]
param(
   [string]$AgentRoot = (Join-Path $PSScriptRoot '../../qqq-print-agent'),
   [string[]]$MavenArguments = @()
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$agent = (Resolve-Path -LiteralPath $AgentRoot).Path
$project = 'src/Qqq.PrintAgent.Core/Qqq.PrintAgent.Core.csproj'
$assembly = Join-Path $agent 'src/Qqq.PrintAgent.Core/bin/Release/net10.0/Qqq.PrintAgent.Core.dll'
Push-Location -LiteralPath $agent
try
{
   # The permission-refusal path also loads AppKit. Copy the locked runtime dependencies.
   dotnet restore $project --locked-mode
   if ($LASTEXITCODE) { throw 'Agent dependency restore failed.' }
   dotnet build $project -c Release --no-restore -warnaserror -p:CopyLocalLockFileAssemblies=true
   if ($LASTEXITCODE) { throw 'Production Core build failed.' }
}
finally { Pop-Location }

Push-Location -LiteralPath (Join-Path $PSScriptRoot 'client')
try
{
   dotnet restore Workload.csproj --locked-mode "-p:CoreAssemblyPath=$assembly"
   if ($LASTEXITCODE) { throw 'Fixture dependency restore failed.' }
   dotnet build Workload.csproj -t:Rebuild -c Release --no-restore -warnaserror "-p:CoreAssemblyPath=$assembly"
   if ($LASTEXITCODE) { throw 'Fixture build failed.' }
}
finally { Pop-Location }

Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try
{
   $wrapper = if ($IsWindows) { './mvnw.cmd' } else { './mvnw' }
   & $wrapper -B -ntp @MavenArguments -Pui-demo compile dependency:build-classpath '-Dmdep.outputFile=target/pilot-cp.txt' '-DincludeScope=runtime'
   if ($LASTEXITCODE) { throw 'QBit compilation or runtime dependency resolution failed.' }
   $separator = [IO.Path]::PathSeparator
   $classpath = 'target/classes' + $separator + (Get-Content -Raw -LiteralPath 'target/pilot-cp.txt').Trim()
   javac -proc:none -encoding UTF-8 -cp $classpath -d target/session-pilot dev/java/SessionPilot.java
   if ($LASTEXITCODE) { throw 'Pilot compilation failed.' }

   # Only publish controlled milestones. No application logs, credentials or document bodies.
   $pilotPath = 'target/session-pilot' + $separator + $classpath
   $report = 'target/session-pilot/' + [Guid]::NewGuid().ToString('N') + '.txt'
   java '-Dlog4j.configurationFile=dev/log4j2.xml' -cp $pilotPath com.kingsrook.qbits.printing.SessionPilot dev/client/bin/Release/net10.0/Workload.dll $report *> $null
   $exitCode = $LASTEXITCODE
   if (-not (Test-Path -LiteralPath $report)) { throw 'Pilot exited without a report.' }
   $result = @(Get-Content -LiteralPath $report)
   Write-Output $result
   if ($exitCode -ne 0 -or $result -cnotcontains 'PASS agent session pilot') { throw 'Agent session pilot failed.' }
}
finally { Pop-Location }
