# nlp-optimize-service 接口实测脚本（验证证据的复现入口）
#
# 用法（Windows PowerShell 5.1，本文件必须保持 UTF-8 BOM）：
#   powershell -NoProfile -ExecutionPolicy Bypass -File api-verify.ps1
# 可选环境变量：
#   STP_API_BASE    平台地址，默认 http://localhost:8081（直连 platform-service，绕过网关）
#   STP_PROBE_USER / STP_PROBE_PASS   复用已有账号登录；不设置则自助注册一个探针账号 nlpsvc_probe_<时分秒>
#
# 说明：
# - 注册接口要求至少授权一个项目，探针账号会被挂到第一个可见项目上；验证完请在「用户管理」里删除探针账号
# - 脚本自建的用例 / 目录 / 环境 / 项目在结束时经接口删除（逻辑删除）
# - 06 / 07 / 08 三步会真实调用 ai_config 配置的大模型，单次 15~50 秒
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$base = 'http://localhost:8081'
if ($env:STP_API_BASE) { $base = $env:STP_API_BASE }
$script:pass = 0
$script:fail = 0

function Call($method, $path, $bodyObj, $sess) {
    $bytes = $null
    if ($null -ne $bodyObj) {
        $json = $bodyObj | ConvertTo-Json -Depth 20 -Compress
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    $code = 0
    $text = ''
    try {
        $r = Invoke-WebRequest -UseBasicParsing -Method $method -Uri "$base$path" -Body $bytes -ContentType 'application/json; charset=utf-8' -WebSession $sess -TimeoutSec 180
        $code = [int]$r.StatusCode
        $ms = New-Object System.IO.MemoryStream
        $r.RawContentStream.Position = 0
        $r.RawContentStream.CopyTo($ms)
        $text = [System.Text.Encoding]::UTF8.GetString($ms.ToArray())
    } catch {
        $resp = $_.Exception.Response
        if ($null -eq $resp) { throw }
        $code = [int]$resp.StatusCode
        $sr = New-Object System.IO.StreamReader($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)
        $text = $sr.ReadToEnd()
    }
    $parsed = $null
    if ($text) {
        $trim = $text.Trim()
        if ($trim.StartsWith('{') -or $trim.StartsWith('[')) {
            try { $parsed = $trim | ConvertFrom-Json } catch { $parsed = $null }
        }
    }
    return @{ code = $code; text = $text; json = $parsed }
}

function Check($name, $cond, $detail) {
    if ($cond) { $script:pass++; Write-Output "PASS  $name  $detail" }
    else { $script:fail++; Write-Output "FAIL  $name  $detail" }
}

function Show-Steps($label, $steps) {
    foreach ($s in $steps) {
        $issues = @($s.issues) -join ';'
        $line = '      {0} step {1} [{2}/{3}] src={4} conf={5} info={6} status={7} issues=[{8}] target={9} :: {10}' -f $label, $s.sequence, $s.operationMethod, $s.operationType, $s.sourceIndex, $s.confidence, $s.informationSource, $s.status, $issues, $s.target, $s.instruction
        Write-Output $line
    }
}

function Head($resp, $n) {
    if ($null -eq $resp.text) { return '' }
    return $resp.text.Substring(0, [Math]::Min($n, $resp.text.Length))
}

$sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$stamp = Get-Date -Format 'HHmmss'
$user = $env:STP_PROBE_USER
$pwd = $env:STP_PROBE_PASS
if (-not $user -or -not $pwd) {
    $user = "nlpsvc_probe_$stamp"
    $pwd = "Probe#$stamp@x"
}
$cleanup = @{ cases = @(); directory = $null; env = $null; project = $null }

try {
    # 1. 探针账号：复用环境变量给定的账号，或自助注册（不带验证码的客户端语义）
    if ($env:STP_PROBE_USER) {
        Write-Output "INFO  01 reuse probe user $user"
    } else {
        $regProjects = (Call GET '/api/platform/auth/register/projects?size=1' $null $sess).json
        $reg = Call POST '/api/platform/auth/register' @{ username = $user; password = $pwd; confirmPassword = $pwd; projectIds = @($regProjects[0].id) } $sess
        Check '01 register probe user' ($reg.code -eq 201) "code=$($reg.code) user=$user"
    }
    $login = Call POST '/api/platform/auth/login' @{ username = $user; password = $pwd } $sess
    Check '02 login' ($login.code -eq 200) "code=$($login.code)"

    # 2. 隔离数据：项目 / 环境 / 目录
    $proj = Call POST '/api/platform/projects' @{ name = "NLP优化服务验收-$stamp"; description = 'nlp-optimize-service API evidence' } $sess
    Check '03 create project' ($proj.code -eq 201 -or $proj.code -eq 200) "code=$($proj.code)"
    $cleanup.project = $proj.json.id
    $pid2 = $proj.json.id
    $env = Call POST '/api/platform/environments' @{ projectId = $pid2; name = "env-opt-$stamp"; baseUrl = 'http://localhost:3000'; variables = '{"账号":"admin01","密码":"pw01"}' } $sess
    Check '04a create environment' ($env.code -eq 201) "code=$($env.code)"
    $cleanup.env = $env.json.id
    $envGet = Call GET ("/api/platform/environments?projectId=" + $pid2) $null $sess
    $envRow = @($envGet.json | Where-Object { $_.id -eq $cleanup.env })[0]
    Check '04b env variables round-trip' ($envGet.code -eq 200 -and $envRow.variables -ceq '{"账号":"admin01","密码":"pw01"}') "stored=$($envRow.variables)"
    $dir = Call POST '/api/platform/case-directories' @{ projectId = $pid2; name = "dir-opt-$stamp" } $sess
    Check '05 create directory' ($dir.code -eq 201 -or $dir.code -eq 200) "code=$($dir.code)"
    $cleanup.directory = $dir.json.id

    # 3. rewrite：创建按钮入口（只做步骤优化，不参数化）
    $nl = '对话框中输入${日期}并发送。'
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $r1 = Call POST '/api/platform/nlp/optimize' @{ nlp = $nl; projectId = $pid2; environmentId = $cleanup.env; mode = 'rewrite' } $sess
    Write-Output "INFO  06 rewrite costMs=$($sw.ElapsedMilliseconds)"
    Check '06a rewrite 200' ($r1.code -eq 200) "code=$($r1.code) $(Head $r1 140)"
    if ($r1.code -eq 200) {
        $j = $r1.json
        $review = @($j.steps | Where-Object { $_.status -eq 'manual_review' }).Count
        $paramSteps = @($j.steps | Where-Object { $_.parameters -contains '日期' }).Count
        $paramSegs = @($j.steps | Where-Object { @($_.segments | Where-Object { $_.type -eq 'parameter' }).Count -ge 1 }).Count
        Check '06b rewrite mode/steps' ($j.mode -eq 'rewrite' -and @($j.steps).Count -ge 2) "mode=$($j.mode) steps=$(@($j.steps).Count)"
        Check '06c placeholder kept + associated' ($j.nlp.Contains('${日期}') -and @($j.parameters) -contains '日期' -and $paramSteps -ge 1) "parameters=$(@($j.parameters) -join ',') paramSteps=$paramSteps"
        Check '06d rewrite does not parameterize' (@($j.appliedParameters).Count -eq 0 -and @($j.suggestions).Count -eq 0) "applied=[$(@($j.appliedParameters) -join ',')] suggestions=$(@($j.suggestions).Count)"
        Check '06e no manual_review step' ($review -eq 0) "manualReview=$review"
        Check '06f segments for highlight' ($paramSegs -ge 1) "stepsWithParamSegments=$paramSegs"
        Show-Steps '06' $j.steps
        Write-Output "      summary: $($j.summary)"
        Write-Output "      nlp: $($j.nlp -replace "`n", ' / ')"
    }

    # 4. full + 环境：AI 优化入口（步骤优化 + 参数化）
    $nl2 = "输入账号 admin01`n点击登录按钮"
    $sw.Restart()
    $r2 = Call POST '/api/platform/nlp/optimize' @{ nlp = $nl2; projectId = $pid2; environmentId = $cleanup.env; mode = 'full' } $sess
    Write-Output "INFO  07 full costMs=$($sw.ElapsedMilliseconds)"
    Check '07a full 200' ($r2.code -eq 200) "code=$($r2.code) $(Head $r2 140)"
    if ($r2.code -eq 200) {
        $j2 = $r2.json
        $sugHit = @($j2.suggestions | Where-Object { $_.Contains('账号') }).Count
        $paramHit = (@($j2.appliedParameters) -contains '账号') -or ($sugHit -ge 1)
        Check '07b full recognizes exact variable' ($j2.mode -eq 'full' -and $paramHit) "applied=[$(@($j2.appliedParameters) -join ',')] suggestions=[$(@($j2.suggestions) -join ' | ')] warnings=[$(@($j2.warnings) -join ' | ')]"
        Check '07c nlp has no leftover raw value after exact apply' (-not $j2.nlp.Contains('admin01')) "nlp=$($j2.nlp -replace "`n", ' / ')"
        Show-Steps '07' $j2.steps
    }

    # 5. full 无环境：不参数化
    $sw.Restart()
    $r3 = Call POST '/api/platform/nlp/optimize' @{ nlp = '清空搜索框，输入${客户名称}，点击查询'; projectId = $pid2; mode = 'full' } $sess
    Write-Output "INFO  08 full-noenv costMs=$($sw.ElapsedMilliseconds)"
    Check '08 full without env' ($r3.code -eq 200 -and @($r3.json.appliedParameters).Count -eq 0 -and $r3.json.nlp.Contains('${客户名称}')) "code=$($r3.code) steps=$(@($r3.json.steps).Count) applied=[$(@($r3.json.appliedParameters) -join ',')]"
    if ($r3.code -eq 200) { Show-Steps '08' $r3.json.steps }

    # 6. 全透传行：不调用模型也能返回
    $r4 = Call POST '/api/platform/nlp/optimize' @{ nlp = '【动态】 输入验证码 1234'; projectId = $pid2; mode = 'rewrite' } $sess
    Check '09 passthrough only' ($r4.code -eq 200 -and $r4.json.steps[0].instruction -eq '【动态】 输入验证码 1234' -and $r4.json.steps[0].dynamic -eq $true) "code=$($r4.code) method=$($r4.json.steps[0].operationMethod) dynamic=$($r4.json.steps[0].dynamic)"

    # 7. 参数校验 400
    $e1 = Call POST '/api/platform/nlp/optimize' @{ nlp = "   `n "; projectId = $pid2; mode = 'rewrite' } $sess
    Check '10a blank nlp 400' ($e1.code -eq 400) "code=$($e1.code) $(Head $e1 120)"
    $e2 = Call POST '/api/platform/nlp/optimize' @{ nlp = '点击登录'; projectId = $pid2; mode = 'whatever' } $sess
    Check '10b invalid mode 400' ($e2.code -eq 400) "code=$($e2.code) $(Head $e2 120)"
    $e3 = Call POST '/api/platform/nlp/optimize' @{ nlp = '点击登录'; projectId = $pid2; environmentId = 'no-such-env'; mode = 'full' } $sess
    Check '10c unknown env 400' ($e3.code -eq 400) "code=$($e3.code) $(Head $e3 120)"
    $e4 = Call POST '/api/platform/nlp/optimize' @{ projectId = $pid2; mode = 'rewrite' } $sess
    Check '10d missing nlp 400' ($e4.code -eq 400) "code=$($e4.code)"

    # 8. 创建用例：带 nlpOptimized 的步骤不再被二次标准化
    if ($r1.code -eq 200) {
        $c1 = Call POST '/api/platform/cases' @{ projectId = $pid2; directoryId = $cleanup.directory; name = "case-opt-flag-$stamp"; nlp = $r1.json.nlp; environmentId = $cleanup.env; nlpOptimized = $true } $sess
        $created1 = $c1.json
        if ($created1 -and $created1.id) { $cleanup.cases += $created1.id }
        $propLeak = $null -ne ($created1.PSObject.Properties['nlpOptimized'])
        Check '11a create with flag' ($c1.code -eq 201) "code=$($c1.code)"
        Check '11b nlp saved verbatim' ($created1.nlp -ceq $r1.json.nlp) "saved=$($created1.nlp -replace "`n", ' / ')"
        Check '11c flag not echoed' (-not $propLeak) "nlpOptimizedProp=$propLeak"
        if ($created1 -and $created1.id) {
            $g1 = Call GET ("/api/platform/cases/" + $created1.id) $null $sess
            Check '11d GET nlp verbatim' ($g1.code -eq 200 -and $g1.json.nlp -ceq $r1.json.nlp) "code=$($g1.code) equal=$($g1.json.nlp -ceq $r1.json.nlp)"
        }

        # 对照：不带标记，同一份文本走原标准化（结果随文本而异，仅记录）
        $c2 = Call POST '/api/platform/cases' @{ projectId = $pid2; directoryId = $cleanup.directory; name = "case-opt-ctrl-$stamp"; nlp = $r1.json.nlp; environmentId = $cleanup.env } $sess
        if ($c2.json -and $c2.json.id) { $cleanup.cases += $c2.json.id }
        $changed = $true
        if ($c2.code -eq 201) { $changed = -not ($c2.json.nlp -ceq $r1.json.nlp) }
        Write-Output "INFO  12 control create without flag: code=$($c2.code) nlpChangedByStandardize=$changed"
    }
    else {
        Write-Output 'SKIP  11/12 create-with-flag checks (rewrite call failed)'
    }
}
catch {
    $script:fail++
    Write-Output "ERROR  $($_.Exception.Message)"
}
finally {
    foreach ($id in $cleanup.cases) { try { $x = Call DELETE "/api/platform/cases/$id" $null $sess; Write-Output "CLEAN case $id -> $($x.code)" } catch { Write-Output "CLEAN case $id -> ERR $($_.Exception.Message)" } }
    if ($cleanup.directory) { try { $x = Call DELETE "/api/platform/case-directories/$($cleanup.directory)" $null $sess; Write-Output "CLEAN directory -> $($x.code)" } catch { Write-Output 'CLEAN directory -> ERR' } }
    if ($cleanup.env) { try { $x = Call DELETE "/api/platform/environments/$($cleanup.env)" $null $sess; Write-Output "CLEAN environment -> $($x.code)" } catch { Write-Output 'CLEAN environment -> ERR' } }
    if ($cleanup.project) { try { $x = Call DELETE "/api/platform/projects/$($cleanup.project)" $null $sess; Write-Output "CLEAN project -> $($x.code)" } catch { Write-Output 'CLEAN project -> ERR' } }
    Write-Output "SUMMARY pass=$($script:pass) fail=$($script:fail) probeUser=$user"
}
