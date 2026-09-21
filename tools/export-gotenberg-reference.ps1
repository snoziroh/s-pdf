<#
.SYNOPSIS
  Converts .docx/.xlsx with Gotenberg the way workflow-module does (development only).

.DESCRIPTION
  POSTs each file to <Url>/forms/libreoffice/convert with no option, which is
  the only call workflow-module's GotenbergPdfConverter makes, and writes
  <OutputDirectory>\<file name>.gotenberg.pdf. Files are uploaded from a copy
  with an ASCII name in %TEMP% (curl and non-ASCII paths do not mix well in
  Windows PowerShell); Gotenberg only needs the extension.

  Start Gotenberg first, for example:
    docker run --rm -p 3003:3000 gotenberg/gotenberg:8

.EXAMPLE
  .\tools\export-gotenberg-reference.ps1 -Path fisca-pdf-maker-core\target\corpus-comparison\inputs `
    -OutputDirectory fisca-pdf-maker-core\target\corpus-comparison\gotenberg
#>
param(
    [Parameter(Mandatory = $true)] [string] $Path,
    [Parameter(Mandatory = $true)] [string] $OutputDirectory,
    [string] $Url = 'http://localhost:3003',
    [int] $TimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'

$files = if (Test-Path -LiteralPath $Path -PathType Container) {
    Get-ChildItem -LiteralPath $Path -File |
        Where-Object { $_.Extension -in '.docx', '.xlsx' -and $_.Name -notlike '~$*' }
} else {
    Get-Item -LiteralPath $Path
}

New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$failed = 0

foreach ($file in $files) {
    $work = Join-Path $env:TEMP ('fisca-lo-' + [guid]::NewGuid() + $file.Extension)
    $pdf = [IO.Path]::ChangeExtension($work, '.pdf')
    Copy-Item -LiteralPath $file.FullName -Destination $work
    try {
        & curl.exe --silent --show-error --fail --max-time $TimeoutSeconds -o $pdf -F "files=@$work" "$Url/forms/libreoffice/convert"
        if ($LASTEXITCODE -ne 0) { throw "curl exit code $LASTEXITCODE" }
        Move-Item -LiteralPath $pdf -Destination (Join-Path $OutputDirectory ($file.Name + '.gotenberg.pdf')) -Force
        Write-Host "OK   $($file.Name)"
    } catch {
        $failed++
        Write-Warning "FAIL $($file.Name): $_"
    } finally {
        Remove-Item -LiteralPath $work -Force -ErrorAction SilentlyContinue
        if (Test-Path -LiteralPath $pdf) { Remove-Item -LiteralPath $pdf -Force }
    }
}

if ($failed -gt 0) { exit 1 }
