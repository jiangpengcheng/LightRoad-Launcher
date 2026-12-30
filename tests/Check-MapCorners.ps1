# Unscaled launcher screenshot with no wallpaper and a contrasting map or floatfixture.
# Example: ./tests/Check-MapCorners.ps1 home.png -Height 672 -Layout three
param(
    [Parameter(Mandatory)][string]$Image,
    [Parameter(Mandatory)][int]$Height, # usable height, excluding the system navigation bar
    [Parameter(Mandatory)][ValidateSet('three','two','expanded')][string]$Layout
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
function Get-ColorDelta([Drawing.Color]$a, [Drawing.Color]$b) {
    [Math]::Max([Math]::Abs($a.R-$b.R), [Math]::Max([Math]::Abs($a.G-$b.G), [Math]::Abs($a.B-$b.B)))
}
$bitmap = [Drawing.Bitmap]::new((Resolve-Path -LiteralPath $Image).Path)
try {
    if ($Height -le 0 -or $Height -gt $bitmap.Height) { throw 'Invalid usable height' }
    # Dashboard.layoutCards / mapBounds truncate origin and size separately.
    $u = [Math]::Min($bitmap.Width / 1200.0, $Height / 640.0)
    $radius = 26 * $u
    $left = [Math]::Floor(106 * $u)
    $top = [Math]::Floor(20 * $u)
    $bottom = $top + [Math]::Floor($Height - 40 * $u)
    switch ($Layout) {
        three { $width = [Math]::Min(($bitmap.Width - 158*$u)*0.41, ($Height - 40*$u)*0.88) }
        two { $width = $bitmap.Width - [Math]::Min(425*$u, $bitmap.Width*0.32) - 122*$u }
        expanded { $top = 0; $bottom = $Height; $width = $bitmap.Width - $left }
    }
    $right = $left + [Math]::Floor($width)
    $bg = $bitmap.GetPixel($left-4, $Height/2)
    if ((Get-ColorDelta $bg ([Drawing.Color]::FromArgb(232,239,249))) -gt 4 -and
        (Get-ColorDelta $bg ([Drawing.Color]::FromArgb(11,19,34))) -gt 4) {
        throw "Expected a flat day/night desktop, got $($bg.Name)"
    }
    foreach ($sx in 1,-1) { foreach ($sy in 1,-1) {
        $x0 = if ($sx -eq 1) { $left } else { $right-1 }
        $y0 = if ($sy -eq 1) { $top } else { $bottom-1 }
        $mixed = $inside = 0
        for ($i=0; $i -lt $radius; $i++) {
            for ($j=0; $j -lt $radius; $j++) {
                $dx = $radius-$i-0.5
                $dy = $radius-$j-0.5
                $d = [Math]::Sqrt($dx*$dx + $dy*$dy) - $radius
                if ($d -lt -4) { break }
                $x = $x0 + $sx*$i
                $y = $y0 + $sy*$j
                $delta = Get-ColorDelta $bg $bitmap.GetPixel($x,$y)
                if ($d -gt 1.5 -and $delta -gt 4) { throw "Map leaks beyond the arc at ($x,$y)" }
                if ($d -lt -1.5 -and $delta -ge 5) { $inside++ }
                # An antialiased edge blends the background and the adjacent inner pixel.
                if ([Math]::Abs($d) -le 1.5 -and $delta -ge 2) {
                    $next = Get-ColorDelta $bg $bitmap.GetPixel(($x+$sx),($y+$sy))
                    if ($next -ge 5 -and $delta -lt 0.9*$next) { $mixed++ }
                }
            }
        }
        if ($inside -lt 4 -or $mixed -lt 2) { throw "Missing map or smooth arc near ($x0,$y0) (inner=$inside, blended=$mixed)" }
    }}
    "PASS $Layout [$left,$top][$right,$bottom] radius=$([Math]::Round($radius,2)) all four corners"
} finally { $bitmap.Dispose() }
