#Requires -Version 7.4
# Copyright 2026 Kingsrook, LLC
# SPDX-License-Identifier: Apache-2.0

# No Docker, network or provider calls; only checks that every copy of the pinned source tuple agrees.
BeforeAll {
   $script:dev = Join-Path $PSScriptRoot '..'


   # Reads one file under dev/ as text.
   function Read-DevFile
   {
      param([string] $RelativePath)

      return Get-Content -LiteralPath (Join-Path $script:dev $RelativePath) -Raw
   }


   # Returns every capture group 1 match of a pattern.
   function Get-Captures
   {
      param([string] $Text, [string] $Pattern)

      return @([regex]::Matches($Text, $Pattern) | ForEach-Object { $_.Groups[1].Value })
   }


   $script:coreSources = @(
      Get-Captures (Read-DevFile 'Invoke-NativeAuth.ps1') "coreSource = '([0-9a-f]{40})'"
      Get-Captures (Read-DevFile 'native-auth/client/Program.cs') 'CoreSource = "([0-9a-f]{40})"'
      Get-Captures (Read-DevFile 'native-auth/Dockerfile.server') 'qqq/archive/([0-9a-f]{40})\.tar\.gz'
      Get-Captures (Read-DevFile 'native-auth/Dockerfile.server') 'NATIVE_CORE_SOURCE=([0-9a-f]{40})'
      Get-Captures (Read-DevFile 'tests/NativeAuth.Tests.ps1') "coreSource = '([0-9a-f]{40})'"
   )
   $script:clientSources = @(
      Get-Captures (Read-DevFile 'Invoke-NativeAuth.ps1') "clientSource = '([0-9a-f]{40})'"
      Get-Captures (Read-DevFile 'native-auth/client/Program.cs') 'ClientSource = "([0-9a-f]{40})"'
      Get-Captures (Read-DevFile 'native-auth/Dockerfile.client') 'qqq-print-agent/archive/([0-9a-f]{40})\.tar\.gz'
      Get-Captures (Read-DevFile 'Dockerfile.client') 'qqq-print-agent/archive/([0-9a-f]{40})\.tar\.gz'
      Get-Captures (Read-DevFile 'tests/NativeAuth.Tests.ps1') "clientSource = '([0-9a-f]{40})'"
   )
}

Describe 'Native-auth fixture source pins' {
   It 'uses one core commit everywhere, and every location is present' {
      $script:coreSources.Count | Should -Be 5
      @($script:coreSources | Select-Object -Unique).Count | Should -Be 1
   }

   It 'uses one client commit everywhere, matching the default workload pin' {
      $script:clientSources.Count | Should -Be 5
      @($script:clientSources | Select-Object -Unique).Count | Should -Be 1
   }

   It 'names the Maven development revision after the core commit, in both server build steps' {
      $text = Read-DevFile 'native-auth/Dockerfile.server'
      $revisions = Get-Captures $text '-D(?:revision|qqq\.version)=(\d+\.\d+\.\d+-native-dev-[0-9a-f]{8})'
      $revisions.Count | Should -Be 2
      @($revisions | Select-Object -Unique).Count | Should -Be 1
      $revisions[0] | Should -BeLike "*-native-dev-$($script:coreSources[0].Substring(0, 8))"
   }

   It 'checks both source archives with a SHA-256, never an unchecked download' {
      Get-Captures (Read-DevFile 'native-auth/Dockerfile.server') 'ADD --checksum=sha256:([0-9a-f]{64}) https://github.com/QRun-IO/qqq/archive/' | Should -HaveCount 1
      Get-Captures (Read-DevFile 'native-auth/Dockerfile.client') 'ADD --checksum=sha256:([0-9a-f]{64}) https://github.com/QRun-IO/qqq-print-agent/archive/' | Should -HaveCount 1
   }

   It 'pins base images by digest' {
      foreach($file in 'native-auth/Dockerfile.server', 'native-auth/Dockerfile.client')
      {
         $images = Get-Captures (Read-DevFile $file) '(?m)^FROM (\S+)'
         $images.Count | Should -BeGreaterThan 0
         foreach($image in $images)
         {
            $image | Should -Match '@sha256:[0-9a-f]{64}'
         }
      }
   }
}
