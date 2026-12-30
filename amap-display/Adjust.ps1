param([Parameter(Mandatory)][string]$Dir)
$ErrorActionPreference='Stop'
$file=Join-Path $Dir 'floatapp/FloatWindowsManage.smali'
$s=[IO.File]::ReadAllText($file)
function Add-BeforeInstruction([string]$source,[string]$instruction,[string]$newCode) {
    if ($source.IndexOf($instruction) -lt 0 -or $source.IndexOf($instruction) -ne $source.LastIndexOf($instruction)) {
        throw "Unexpected overlay code near $instruction"
    }
    return $source.Replace($instruction,$newCode+"`n    "+$instruction)
}
$s=Add-BeforeInstruction $s 'invoke-virtual {p0}, Lfloatapp/FloatWindowsManage;->showMap()V' 'invoke-static {p1}, Lfloatapp/MapCrop;->mode(Landroid/content/Intent;)V'
foreach($op in @('addView','updateViewLayout')){
    $s=Add-BeforeInstruction $s ('invoke-interface {v3, v4, v5}, Landroid/view/WindowManager;->'+$op+'(Landroid/view/View;Landroid/view/ViewGroup$LayoutParams;)V') 'invoke-static {v4, v5}, Lfloatapp/MapCrop;->apply(Landroid/widget/FrameLayout;Landroid/view/WindowManager$LayoutParams;)V'
}
[IO.File]::WriteAllText($file,$s)
