<#
.SYNOPSIS
  Exports Office reference PDFs for fidelity comparison (development only).

.DESCRIPTION
  For each .docx/.xlsx given (file or directory), opens a copy in %TEMP% with
  Word or Excel through COM and exports a PDF. Each export runs in its own job
  with a timeout because a COM call occasionally hangs.

  Output name: <OutputDirectory>\<file name>.reference.pdf, or when
  -FixtureLayout is set, reference.pdf next to the input (fixtures/corpus/*/*/input.docx).

.EXAMPLE
  .\tools\export-office-reference.ps1 -Path D:\Workplace\TestFiles -OutputDirectory $env:TEMP\refs
  .\tools\export-office-reference.ps1 -Path fixtures\corpus\docx -FixtureLayout
#>
param(
    [Parameter(Mandatory = $true)] [string] $Path,
    [string] $OutputDirectory,
    [switch] $FixtureLayout,
    [int] $TimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'

$inputs = if (Test-Path -LiteralPath $Path -PathType Container) {
    Get-ChildItem -LiteralPath $Path -Recurse -File -Include *.docx, *.xlsx |
        Where-Object { $_.Name -notlike '~$*' -and (-not $FixtureLayout -or $_.BaseName -eq 'input') }
} else {
    Get-Item -LiteralPath $Path
}

if (-not $FixtureLayout) {
    if (-not $OutputDirectory) { throw 'OutputDirectory is required unless -FixtureLayout is set' }
    New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
}

$export = {
    param($source, $target)
    $ErrorActionPreference = 'Stop'

    # Office rejects calls with RPC_E_SERVERCALL_RETRYLATER while it is still starting or busy.
    function Retry([scriptblock] $call) {
        for ($attempt = 1; ; $attempt++) {
            try { return & $call } catch {
                $busy = $_.Exception.HResult -eq -2147417846 -or $_.Exception.InnerException.HResult -eq -2147417846
                if (-not $busy -or $attempt -ge 60) { throw }
                Start-Sleep -Milliseconds 500
            }
        }
    }
    $work = Join-Path $env:TEMP ("fisca-ref-" + [guid]::NewGuid() + [IO.Path]::GetExtension($source))
    Copy-Item -LiteralPath $source -Destination $work
    try {
        if ($work.EndsWith('.docx')) {
            $word = New-Object -ComObject Word.Application
            try {
                Retry { $word.DisplayAlerts = 0 }
                # FileName, ConfirmConversions, ReadOnly, AddToRecentFiles, PasswordDocument, PasswordTemplate,
                # Revert, WritePasswordDocument, WritePasswordTemplate, Format, Encoding, Visible,
                # OpenAndRepair, DocumentDirection, NoEncodingDialog
                $document = Retry { $word.Documents.Open($work, $false, $false, $false, '', '', $false, '', '', 0, 0, $false, $false, 0, $true) }
                Retry { $document.ExportAsFixedFormat($target, 17) }
                Retry { $document.Close(0) }
            } finally {
                try { $word.Quit() } catch { }
                [void][Runtime.InteropServices.Marshal]::ReleaseComObject($word)
            }
        } else {
            $excel = New-Object -ComObject Excel.Application
            try {
                Retry { $excel.DisplayAlerts = $false }
                $workbook = Retry { $excel.Workbooks.Open($work, 0, $false) }
                Retry { $workbook.ExportAsFixedFormat(0, $target) }
                Retry { $workbook.Close($false) }
            } finally {
                try { $excel.Quit() } catch { }
                [void][Runtime.InteropServices.Marshal]::ReleaseComObject($excel)
            }
        }
    } finally {
        Remove-Item -LiteralPath $work -Force -ErrorAction SilentlyContinue
    }
}

$failed = 0

foreach ($file in $inputs) {
    $target = if ($FixtureLayout) {
        Join-Path $file.DirectoryName 'reference.pdf'
    } else {
        Join-Path (Resolve-Path $OutputDirectory) ($file.Name + '.reference.pdf')
    }

    $job = Start-Job -ScriptBlock $export -ArgumentList $file.FullName, $target

    if (Wait-Job $job -Timeout $TimeoutSeconds) {
        try {
            Receive-Job $job | Out-Null
            Write-Output ("exported  {0} -> {1}" -f $file.FullName, $target)
        } catch {
            $failed++
            Write-Output ("FAILED    {0}: {1}" -f $file.FullName, $_)
        }
    } else {
        $failed++
        Stop-Job $job
        Write-Output ("TIMEOUT   {0}" -f $file.FullName)
    }

    Remove-Job $job -Force
}

exit $failed
