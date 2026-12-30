#Requires -Version 7.3
param([Parameter(Mandatory)][string]$Dir)
$ErrorActionPreference = 'Stop'

# This is the smali emitted by baksmali for the supplied 9.1.0.600087 APK.
# Fail before writing either class if a call site or register assignment changed.
function Replace-InputSite([string]$Source, [string]$Old, [string]$New) {
    $oldText = $Old.ReplaceLineEndings("`n")
    $index = $Source.IndexOf($oldText, [StringComparison]::Ordinal)
    if ($index -lt 0 -or $index -ne $Source.LastIndexOf($oldText, [StringComparison]::Ordinal)) {
        throw "Expected a single input call site near $Old"
    }
    $Source.Replace($oldText, $New.ReplaceLineEndings("`n"))
}

$base = (Resolve-Path -LiteralPath $Dir).Path
$windowFile = Join-Path $base 'floatapp/FloatWindowsManage.smali'
$inputFile = Join-Path $base 'q80.smali'
$window = [IO.File]::ReadAllText($windowFile).ReplaceLineEndings("`n")
$inputCode = [IO.File]::ReadAllText($inputFile).ReplaceLineEndings("`n")
if ($window.Contains('Lfloatapp/MapInput;') -or $inputCode.Contains('Lfloatapp/MapInput;')) {
    throw 'Input bridge already installed. Start with an unmodified smali extraction.'
}

$show = '    invoke-virtual {p0}, Lfloatapp/FloatWindowsManage;->showMap()V'
$window = Replace-InputSite $window $show (@'
    invoke-static {p1}, Lfloatapp/MapInput;->session(Landroid/content/Intent;)V

'@ + "`n" + $show)
$add = '    invoke-interface {v3, v4, v5}, Landroid/view/WindowManager;->addView(Landroid/view/View;Landroid/view/ViewGroup$LayoutParams;)V'
$window = Replace-InputSite $window $add ($add + "`n`n" + @'
    invoke-static {v4}, Lfloatapp/MapInput;->mounted(Landroid/widget/FrameLayout;)V

    invoke-static {v4}, Lq80;->mapHostChanged(Landroid/widget/FrameLayout;)V
'@)
$remove = '    invoke-interface {v0, v1}, Landroid/view/WindowManager;->removeViewImmediate(Landroid/view/View;)V'
$window = Replace-InputSite $window $remove (@'
    invoke-static {v1}, Lq80;->mapHostChanged(Landroid/widget/FrameLayout;)V

    invoke-static {}, Lfloatapp/MapInput;->unmount()V

'@ + "`n" + $remove)

$inputCode = Replace-InputSite $inputCode '    invoke-virtual {p1, v0}, Landroid/view/ViewGroup;->addView(Landroid/view/View;)V' '    invoke-static {p1, v0}, Lfloatapp/MapInput;->attach(Landroid/view/ViewGroup;Landroid/view/View;)V'
$decor = @'
    iput-object v0, p0, Lq80;->b:Landroid/view/View;

    const v3, 0x1020002
'@
$inputCode = Replace-InputSite $inputCode $decor (@'
    invoke-static {v0}, Lfloatapp/MapInput;->decor(Landroid/view/View;)Landroid/view/View;

    move-result-object v0

'@ + "`n" + $decor)
$prepare = @'
.method public static c(Landroid/view/View;)V
    .registers 8
'@
$inputCode = Replace-InputSite $inputCode $prepare ($prepare + "`n`n" + @'
    invoke-static {p0}, Lfloatapp/MapInput;->prepare(Landroid/view/View;)Z
    move-result v0
    if-eqz v0, :original_keyboard
    return-void

    :original_keyboard
'@)

$deferred = '    invoke-virtual {v0, v3, v4, v5}, Landroid/os/Handler;->postDelayed(Ljava/lang/Runnable;J)Z'
$inputCode = Replace-InputSite $inputCode $deferred @'
    iget-object v1, p0, Lq80;->c:Lp80;
    invoke-static {v0, v3, v4, v5, v1}, Lfloatapp/MapInput;->deferObserver(Landroid/os/Handler;Ljava/lang/Runnable;JLandroid/view/View;)V
    const/4 v1, 0x0
'@

# The overlay may already have detached the editor when a delayed hide arrives.
$oldRemove = @'
    invoke-virtual {v0}, Landroid/widget/EditText;->getParent()Landroid/view/ViewParent;

    move-result-object v0

    check-cast v0, Landroid/view/ViewGroup;

    iget-object v2, p0, Lq80;->c:Lp80;

    invoke-virtual {v0, v2}, Landroid/view/ViewGroup;->removeView(Landroid/view/View;)V

    iput-object v1, p0, Lq80;->c:Lp80;
'@
$newRemove = @'
    invoke-static {v0}, Lfloatapp/MapInput;->detach(Landroid/view/View;)V

    invoke-virtual {v0}, Landroid/widget/EditText;->getParent()Landroid/view/ViewParent;

    move-result-object v0

    instance-of v2, v0, Landroid/view/ViewGroup;

    if-eqz v2, :map_editor_removed

    check-cast v0, Landroid/view/ViewGroup;

    iget-object v2, p0, Lq80;->c:Lp80;

    invoke-virtual {v0, v2}, Landroid/view/ViewGroup;->removeView(Landroid/view/View;)V

    :map_editor_removed
    iput-object v1, p0, Lq80;->c:Lp80;
'@
$inputCode = Replace-InputSite $inputCode $oldRemove $newRemove

# q80 caches both the content root and the global layout observer across
# searches. Drop them only for a window the bridge owns or is taking over.
# Skip the native keyboard-hidden notification if there was no active editor.
$inputCode += "`n" + @'
.method public static mapHostChanged(Landroid/widget/FrameLayout;)V
    .registers 3

    invoke-static {}, Lr80;->g()Lr80;
    move-result-object v0
    iget-object v0, v0, Lr80;->c:Lq80;
    if-eqz v0, :done

    iget-object v1, v0, Lq80;->a:Landroid/view/ViewGroup;
    if-eqz v1, :done
    if-eq v1, p0, :clear_host

    iget v1, v0, Lq80;->h:I
    if-nez v1, :done
    iget-object v1, v0, Lq80;->b:Landroid/view/View;
    if-eqz v1, :done
    invoke-static {v1}, Lfloatapp/MapInput;->decor(Landroid/view/View;)Landroid/view/View;
    move-result-object v1
    if-ne v1, p0, :done

    :clear_host
    iget-object v1, v0, Lq80;->c:Lp80;
    if-eqz v1, :clear_root
    invoke-virtual {v0}, Lq80;->b()V

    :clear_root
    invoke-virtual {v0}, Lq80;->d()V
    const/4 v1, 0x0
    iput-boolean v1, v0, Lq80;->p:Z

    :done
    return-void
.end method
'@ + "`n"

[IO.File]::WriteAllText($windowFile, $window)
[IO.File]::WriteAllText($inputFile, $inputCode)
