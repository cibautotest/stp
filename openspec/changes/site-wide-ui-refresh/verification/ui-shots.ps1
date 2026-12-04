# 全站 UI 重构的截图验收脚本（Windows PowerShell 5.1，本文件必须保持 UTF-8 BOM）
#
# 用法（platform :8081 与前端 :3000 需已启动）：
#   powershell -NoProfile -ExecutionPolicy Bypass -File ui-shots.ps1 -Login -Pages home,cases   # 登录页 + 指定页面
#   powershell -NoProfile -ExecutionPolicy Bypass -File ui-shots.ps1 -Pages ""                   # 只拍登录页
# 输出：同目录 p2-ui-base\<页面>_<宽>x<高>.jpg（1280×720 / 1366×768 / 1440×900 / 1600×900 / 1920×1080 / 2560×1440）
# 每张截图后用 eval 探测：sw/cw（文档滚动宽 / 可视宽）、mainSW/mainCW（主内容区）、menuOverflow（侧栏菜单溢出）、sidebar（侧栏宽度）
#
# 说明：
# - 登录态用 start-platform.bat 里记载的本地开发默认账号经接口换取 Cookie，脚本不打印令牌
# - hash 路由同页切换不会重新加载，所以每个页面先打开 about:blank 再进入
param([string]$Pages = 'home,cases,plans,reports,plugins,users', [switch]$Login)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$base = 'http://localhost:3000'
$outDir = 'c:\Users\JakeTang\stp\stp_20261130\stp\openspec\changes\site-wide-ui-refresh\verification\p2-ui-base'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$env:AGENT_BROWSER_SCREENSHOT_FORMAT = 'jpeg'
$env:AGENT_BROWSER_SCREENSHOT_QUALITY = '80'

# 文档记载的本地开发默认账号（start-platform.bat），经接口登录换取 Cookie，不在输出中打印
$bat = [System.IO.File]::ReadAllText('c:\Users\JakeTang\stp\stp_20261130\stp\start-platform.bat', [System.Text.Encoding]::GetEncoding(936))
$m = [regex]::Match($bat, 'sysadmin\s*/\s*([A-Za-z0-9@_.\-]+)')
if (-not $m.Success) { throw 'default dev account not found in start-platform.bat' }

function Ab([string[]]$argv) {
    $o = & agent-browser @argv 2>&1
    return (@($o) | ForEach-Object { "$_" }) -join "`n"
}

function Shot($name, $w, $h) {
    Start-Sleep -Milliseconds 1500
    $path = Join-Path $outDir ("{0}_{1}x{2}.jpg" -f $name, $w, $h)
    $null = Ab @('screenshot', $path)
    $probe = "JSON.stringify({sw:document.documentElement.scrollWidth,cw:document.documentElement.clientWidth,mainSW:(function(){var e=document.querySelector('.main-content');return e?e.scrollWidth:0})(),mainCW:(function(){var e=document.querySelector('.main-content');return e?e.clientWidth:0})(),menuOverflow:(function(){var w=document.querySelector('.sidebar-scroll .el-scrollbar__wrap');return w?(w.scrollHeight-w.clientHeight):-1})(),sidebar:(function(){var e=document.querySelector('.sidebar');return e?Math.round(e.getBoundingClientRect().width):0})(),route:location.hash,title:((document.querySelector('.header-title')||{}).textContent||'')})"
    $r = Ab @('eval', $probe)
    $jsonText = $r
    try {
        $raw = ($r -split "`n" | Where-Object { $_.Trim().StartsWith('"') } | Select-Object -Last 1)
        $obj = ($raw | ConvertFrom-Json) | ConvertFrom-Json
        $jsonText = "sw=$($obj.sw)/cw=$($obj.cw) mainSW=$($obj.mainSW)/mainCW=$($obj.mainCW) menuOverflow=$($obj.menuOverflow) sidebar=$($obj.sidebar) route=$($obj.route) title=$($obj.title)"
    } catch { }
    Write-Output ("SHOT  {0} {1}x{2}  {3}" -f $name, $w, $h, $jsonText)
    if (-not (Test-Path $path)) { Write-Output "ERROR  screenshot missing: $path" }
}

$viewports = @(@(1280, 720), @(1366, 768), @(1440, 900), @(1600, 900), @(1920, 1080), @(2560, 1440))
$pageList = @($Pages -split ',' | Where-Object { $_ })

try {
    if ($Login) {
        $null = Ab @('cookies', 'clear')
        foreach ($v in $viewports) {
            $null = Ab @('set', 'viewport', "$($v[0])", "$($v[1])")
            $null = Ab @('open', 'about:blank')
            $null = Ab @('open', "$base/#/login")
            Shot 'login' $v[0] $v[1]
        }
    }
    if ($pageList.Count -gt 0) {
        $json = @{ username = 'sysadmin'; password = $m.Groups[1].Value } | ConvertTo-Json -Compress
        $null = Invoke-WebRequest -UseBasicParsing -Method Post -Uri 'http://localhost:8081/api/platform/auth/login' -Body ([System.Text.Encoding]::UTF8.GetBytes($json)) -ContentType 'application/json' -SessionVariable sess
        $tokenCookie = $sess.Cookies.GetCookies('http://localhost:8081') | Where-Object { $_.Name -eq 'token' } | Select-Object -First 1
        if (-not $tokenCookie) { throw 'no token cookie' }
        $null = Ab @('open', "$base/#/login")
        $null = Ab @('cookies', 'set', 'token', $tokenCookie.Value, '--url', $base)
        foreach ($v in $viewports) {
            $null = Ab @('set', 'viewport', "$($v[0])", "$($v[1])")
            foreach ($pg in $pageList) {
                $null = Ab @('open', 'about:blank')
                $null = Ab @('open', "$base/#/$pg")
                Shot $pg $v[0] $v[1]
            }
        }
    }
}
catch {
    Write-Output "ERROR  $($_.Exception.Message)"
}
finally {
    Write-Output ("FILES  " + @(Get-ChildItem $outDir -Filter *.jpg).Count)
}
