#Requires -Version 7.3
# Offline check, for the 1280x720 Android 4.4 AVD in 3D north-up. No device access.
param([Parameter(Mandatory)][string]$Split,[Parameter(Mandatory)][string]$Expanded)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
function Measure-CompassNorth([string]$file,[int]$centerX) {
    $b=[Drawing.Bitmap]::new((Resolve-Path -LiteralPath $file).Path)
    try {
        if($b.Width -ne 1280 -or $b.Height -ne 720){throw 'Expected a 1280 x 720 AVD capture'}
        $xs=@()
        # In this test scene the red compass character is directly above the car.
        for ($x=$centerX-24;$x -le $centerX+24;$x++) {
            for ($y=420;$y -le 470;$y++) {
                $c=$b.GetPixel($x,$y)
                if ($c.G -lt 100 -and $c.B -lt 110 -and $c.R -gt 195){$xs+=$x}
            }
        }
        $m=$xs | Measure-Object -Minimum -Maximum
        if($m.Count -lt 50){throw "Missing or undersized compass in $file"}
        $p=($m.Minimum+$m.Maximum)/2
        if([Math]::Abs($p-$centerX) -gt 1){throw "Unexpected center $p"}
        [pscustomobject]@{Image=$file; Position=$p; Width=$m.Maximum-$m.Minimum+1; Pixels=$m.Count}
    } finally {$b.Dispose()}
}
$small=Measure-CompassNorth $Split 482
$large=Measure-CompassNorth $Expanded 695
$small
$large
if ([Math]::Abs($small.Width-$large.Width) -gt 1 -or $small.Width -lt 15) {throw 'Unexpected compass scale'}
'PASS'
