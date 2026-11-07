#Requires -Version 7.4
# Copyright 2026 Kingsrook, LLC
# SPDX-License-Identifier: Apache-2.0

<#
.SYNOPSIS
Retargets the opt-in native-auth Docker fixture to a new immutable source tuple.
.DESCRIPTION
The pinned core commit, its archive checksum, the Maven development revision, and the pinned
client commit and checksum appear in several files. Editing them by hand drifts. This script
reads the current values from Invoke-NativeAuth.ps1, replaces every literal occurrence inside
dev/ only, and fails unless each old value was found and no old value remains. It needs no
network, Docker or Maven, and never fetches or verifies an archive: the caller supplies the
SHA-256 from the immutable source. Run NativeAuthPins.Tests.ps1 afterwards.
.EXAMPLE
pwsh ./dev/Set-NativeAuthPins.ps1 -CoreCommit <40 hex> -CoreArchiveSha256 <64 hex> -CoreVersionBase 4.1.0
#>
[CmdletBinding(SupportsShouldProcess)]
param(
   [Parameter(Mandatory)][ValidatePattern('^[0-9a-f]{40}$')][string] $CoreCommit,
   [Parameter(Mandatory)][ValidatePattern('^[0-9a-f]{64}$')][string] $CoreArchiveSha256,
   [Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string] $CoreVersionBase,
   [ValidatePattern('^[0-9a-f]{40}$')][string] $ClientCommit,
   [ValidatePattern('^[0-9a-f]{64}$')][string] $ClientArchiveSha256
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if([bool]$ClientCommit -ne [bool]$ClientArchiveSha256)
{
   throw 'Supply the client commit and its archive SHA-256 together, or neither.'
}

$dev = $PSScriptRoot
$pinScript = Join-Path $dev 'Invoke-NativeAuth.ps1'
$serverDockerfile = Join-Path $dev 'native-auth/Dockerfile.server'
$clientDockerfile = Join-Path $dev 'native-auth/Dockerfile.client'


# Returns the single capture of a pattern in a file or throws; the file is the pin's source of truth.
function Get-Pin
{
   param([string] $Path, [string] $Pattern)

   $found = [regex]::Matches((Get-Content -LiteralPath $Path -Raw), $Pattern)
   if($found.Count -lt 1)
   {
      throw "Pin not found in $([IO.Path]::GetFileName($Path))."
   }
   return $found[0].Groups[1].Value
}


$oldCore = Get-Pin $pinScript "\`$coreSource = '([0-9a-f]{40})'"
$oldClient = Get-Pin $pinScript "\`$clientSource = '([0-9a-f]{40})'"
$oldCoreSum = Get-Pin $serverDockerfile 'ADD --checksum=sha256:([0-9a-f]{64}) https://github.com/QRun-IO/qqq/archive/'
$oldClientSum = Get-Pin $clientDockerfile 'ADD --checksum=sha256:([0-9a-f]{64}) https://github.com/QRun-IO/qqq-print-agent/archive/'
$oldRevision = Get-Pin $serverDockerfile '-Drevision=(\S+)'
$newRevision = "$CoreVersionBase-native-dev-$($CoreCommit.Substring(0, 8))"

$replacements = [ordered]@{
   $oldCore = $CoreCommit
   $oldCoreSum = $CoreArchiveSha256
   $oldRevision = $newRevision
}
if($ClientCommit)
{
   $replacements[$oldClient] = $ClientCommit
   $replacements[$oldClientSum] = $ClientArchiveSha256
}

$files = Get-ChildItem -LiteralPath $dev -Recurse -File -Include '*.ps1', '*.cs', '*.md', '*.yaml', '*.sh', '*.java', 'Dockerfile.*' |
   Where-Object { $_.FullName -ne $PSCommandPath -and $_.Name -ne 'NativeAuthPins.Tests.ps1' }
$seen = @{}
foreach($file in $files)
{
   $text = [IO.File]::ReadAllText($file.FullName)
   $updated = $text
   foreach($pair in $replacements.GetEnumerator())
   {
      if($updated.Contains($pair.Key))
      {
         $seen[$pair.Key] = $true
         $updated = $updated.Replace($pair.Key, $pair.Value)
      }
   }
   if(-not [string]::Equals($text, $updated, [StringComparison]::Ordinal) -and $PSCmdlet.ShouldProcess($file.FullName, 'Retarget pins'))
   {
      [IO.File]::WriteAllText($file.FullName, $updated, [Text.UTF8Encoding]::new($false))
   }
}

foreach($old in $replacements.Keys)
{
   if(-not $seen.ContainsKey($old))
   {
      throw "A current pin was never found in dev/: $($old.Substring(0, 8))..."
   }
}

# The Maven development revision is also written next to -Dqqq.version in the server build.
if(-not $WhatIfPreference)
{
   $serverText = [IO.File]::ReadAllText($serverDockerfile)
   if(([regex]::Matches($serverText, [regex]::Escape($newRevision))).Count -ne 2)
   {
      throw 'Expected the new development revision exactly twice in Dockerfile.server.'
   }
}
Write-Output "Retargeted to core $($CoreCommit.Substring(0, 8)); run dev/tests/NativeAuthPins.Tests.ps1 and the fixture."
