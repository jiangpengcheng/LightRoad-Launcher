#Requires -Version 7.3
# Offline only. Boxes are specific to the original 1280 x 720 test captures.
param([string]$Directory = (Join-Path $PSScriptRoot '../dist/AMap-9.1-DPI-Screens'))
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

function Measure-Glyph([Drawing.Bitmap]$Image, [int[]]$Box, [string]$Kind) {
    $min = [Math]::Max($Image.Width,$Image.Height)
    $max = -1
    for ($y=$Box[1]; $y -lt $Box[3]; $y++) {
        for ($x=$Box[0]; $x -lt $Box[2]; $x++) {
            $c = $Image.GetPixel($x,$y)
            $hit = switch ($Kind) {
                'Plus' { $c.R -lt 140 -and $c.G -lt 150 -and $c.B -lt 160 }
                'Arrow' { $c.R -lt 169 -and $c.G -lt 169 -and $c.B -lt 169 -and [Math]::Abs([int]$c.R - $c.B) -lt 8 }
                'North' { $c.R -gt 200 -and $c.G -lt 110 -and $c.B -lt 110 }
                'TextHeight' { $c.R -gt 180 -and $c.G -gt 180 -and $c.B -gt 180 }
                'LabelHeight' { $c.R -lt 160 -and $c.G -lt 176 -and $c.B -lt 211 -and ([int]$c.B-$c.R) -gt 23 }
                'RouteHeight' { $c.R -lt 117 -and $c.G -lt 130 -and $c.B -lt 181 -and ([int]$c.B-$c.R) -gt 30 }
            }
            if ($hit) {
                $coordinate = if ($Kind.EndsWith('Height')) { $y } else { $x }
                $min = [Math]::Min($min,$coordinate)
                $max = [Math]::Max($max,$coordinate)
            }
        }
    }
    if ($max -lt $min) {throw "Missing $Kind"}
    $max - $min + 1
}

function Measure-Scene([string]$Name,[int[]]$Plus,[int[]]$Arrow,[int[]]$North,
                       [int[]]$Distance,[int[]]$Road,[int[]]$Place,[int[]]$Route) {
    $file = Join-Path $Directory "$Name.png"
    $b = [Drawing.Bitmap]::new((Resolve-Path -LiteralPath $file).Path)
    try {
        if ($b.Width -ne 1280 -or $b.Height -ne 720) {throw "Unexpected resolution in $file"}
        [pscustomobject]@{
            Image = $Name
            PlusWidth = if ($Plus) {Measure-Glyph $b $Plus Plus}
            ArrowWidth = if ($Arrow) {Measure-Glyph $b $Arrow Arrow}
            NorthWidth = if ($North) {Measure-Glyph $b $North North}
            NumberHeight = if ($Distance) {Measure-Glyph $b $Distance TextHeight}
            StreetHeight = if ($Road) {Measure-Glyph $b $Road TextHeight}
            PlaceHeight = if ($Place) {Measure-Glyph $b $Place LabelHeight}
            RouteHeight = if ($Route) {Measure-Glyph $b $Route RouteHeight}
        }
    } finally { $b.Dispose() }
}

Measure-Scene dual-base (783,526,830,566) (450,455,515,490) (462,429,500,459) -Place (511,386,594,406)
Measure-Scene dual-350 (783,526,830,566) (450,455,515,490) (462,429,500,459) -Place (511,386,594,406)
Measure-Scene dual-both -Plus (756,470,816,536)
Measure-Scene dual-test (783,526,830,566) (447,447,516,489) (462,422,500,448) -Place (517,380,621,407)
Measure-Scene dual-expanded (1177,478,1235,538) (655,451,736,510) (670,415,720,454) -Place (739,360,847,388)
Measure-Scene dual-restore (783,526,830,566) (447,447,516,489) (462,422,500,448) -Place (517,380,621,407)
Measure-Scene dual-nav-base -Distance (204,50,262,104) -Road (195,104,333,134) -Route (170,558,209,598)
Measure-Scene dual-nav-test -Distance (204,50,262,104) -Road (195,104,333,134) -Route (256,570,304,617)
Measure-Scene dual-full-base -Distance (260,55,346,130) -Road (259,130,430,181)
Measure-Scene dual-full-test -Distance (260,55,346,130) -Road (259,130,430,181)
foreach ($name in '160','250','350') {
    Measure-Scene "portrait-$name" (509,546,549,583) (375,496,417,526) (382,478,410,499)
}
Measure-Scene portrait-both (488,505,539,551) (392,489,455,531) (400,466,440,495)
Measure-Scene portrait-map (509,546,549,583) (371,489,427,531) (382,466,414,493)
Measure-Scene expanded-160 (1190,498,1243,552) (657,455,733,507) (680,430,710,458)
foreach ($name in '250','350','both','map') {
    Measure-Scene "expanded-$name" (1177,478,1235,538) (655,451,736,510) (670,415,720,454)
}

