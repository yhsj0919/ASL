param(
    [Parameter(Mandatory)][string]$Screen,
    [Parameter(Mandatory)][string]$Reference
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$screenImage = [Drawing.Bitmap]::new((Resolve-Path -LiteralPath $Screen).Path)
$referenceImage = [Drawing.Bitmap]::new((Resolve-Path -LiteralPath $Reference).Path)
try {
    $width = $referenceImage.Width
    $height = $referenceImage.Height
    $centerX = [int](($screenImage.Width - $width) / 2)
    $centerY = [int](($screenImage.Height - $height) / 2)
    if ($centerX -lt 0 -or $centerY -lt 0) { throw 'Reference exceeds Android screen size.' }

    # The tablet test uses a centered window. Allow for title bar and system insets.
    $best = [double]::PositiveInfinity
    $bestX = 0
    $bestY = 0
    foreach ($dy in -16..44) {
        foreach ($dx in -4..4) {
            $left = $centerX + $dx
            $top = $centerY + $dy
            if ($left -lt 0 -or $top -lt 0 -or $left + $width -gt $screenImage.Width -or
                $top + $height -gt $screenImage.Height) { continue }
            $rs = 0
            $gs = 0
            $bs = 0
            $samples = 0
            for ($y = 16; $y -lt $height - 16; $y += 31) {
                for ($x = 16; $x -lt $width - 16; $x += 31) {
                    $expected = $referenceImage.GetPixel($x, $y)
                    $actual = $screenImage.GetPixel($left + $x, $top + $y)
                    $rs += [Math]::Abs($expected.R - $actual.R)
                    $gs += [Math]::Abs($expected.G - $actual.G)
                    $bs += [Math]::Abs($expected.B - $actual.B)
                    $samples++
                }
            }
            if ($samples -lt 300) { throw 'Too few pixels for the color check.' }
            $error = ($rs + $gs + $bs) / (3 * $samples)
            if ($error -lt $best) {
                $best = $error
                $bestX = $left
                $bestY = $top
            }
        }
    }
    # Averaging small patches isolates color from fractional compositor sampling.
    $rError = 0
    $gError = 0
    $bError = 0
    $pixels = 0
    for ($y = 16; $y -lt $height - 16; $y += 31) {
        for ($x = 16; $x -lt $width - 16; $x += 31) {
            $dr = 0
            $dg = 0
            $db = 0
            foreach ($dy in -3..3) {
                foreach ($dx in -3..3) {
                    $expected = $referenceImage.GetPixel($x + $dx, $y + $dy)
                    $actual = $screenImage.GetPixel($bestX + $x + $dx, $bestY + $y + $dy)
                    $dr += $expected.R - $actual.R
                    $dg += $expected.G - $actual.G
                    $db += $expected.B - $actual.B
                    $pixels++
                }
            }
            $rError += [Math]::Abs($dr)
            $gError += [Math]::Abs($dg)
            $bError += [Math]::Abs($db)
        }
    }
    $colorError = ($rError + $gError + $bError) / (3 * $pixels)
    $worstChannel = [Math]::Max($rError, [Math]::Max($gError, $bError)) / $pixels
    Write-Output ('Android color: patch MAE={0:F3}/255 max-channel MAE={1:F3}/255 pixel MAE={2:F3}/255 origin={3},{4}' -f $colorError, $worstChannel, $best, $bestX, $bestY)
    if ($colorError -gt 8 -or $worstChannel -gt 12 -or $best -gt 30) {
        throw 'Android screen color differs from the software reference.'
    }
} finally {
    $screenImage.Dispose()
    $referenceImage.Dispose()
}