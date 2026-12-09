# 集成验证：插件导出弹窗依赖的两个平台接口（真实后端）
#   1) POST /api/platform/environments          —— 插件「新建执行环境」点「生成用例」时发出
#   2) POST /api/platform/execute/create-and-execute —— 选了执行环境时不带登录方式与测试网址，
#      由平台回退到环境的默认登录账户
# 运行：powershell -NoProfile -ExecutionPolicy Bypass -File integration-api.ps1
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$base = if ($env:STP_PLATFORM_URL) { $env:STP_PLATFORM_URL } else { 'http://localhost:8081' }
$user = if ($env:STP_USER) { $env:STP_USER } else { 'sysadmin' }
$pass = if ($env:STP_PASS) { $env:STP_PASS } else { 'admin123' }
$utf8 = New-Object System.Text.UTF8Encoding($false)

$script:results = @()
function Check($name, $ok, $detail) {
  $script:results += [pscustomobject]@{ name = $name; ok = [bool]$ok; detail = [string]$detail }
  Write-Output ((@('FAIL ', 'PASS ')[[int][bool]$ok]) + $name + $(if ($ok) { '' } else { '  -> ' + $detail }))
}
function Post($url, $obj) {
  $json = ConvertTo-Json -InputObject $obj -Depth 8 -Compress
  Invoke-RestMethod -Method Post -Uri $url -ContentType 'application/json; charset=utf-8' -Headers $script:h -Body ($utf8.GetBytes($json))
}
function Delete($url) {
  Invoke-RestMethod -Method Delete -Uri $url -Headers $script:h
}
# PowerShell 5.1 把不带 charset 的 JSON 响应按 Latin-1 解码，中文需要转回 UTF-8 再比较
function U($s) {
  if ($null -eq $s) { return $s }
  [System.Text.Encoding]::UTF8.GetString([System.Text.Encoding]::GetEncoding(28591).GetBytes($s))
}

$token = (Post "$base/api/platform/auth/login" @{ username = $user; password = $pass }).token
$script:h = @{ Authorization = "Bearer $token" }
$tag = '插件集成验证' + (Get-Date -Format 'HHmmss')
$project = $null; $dir = $null; $login = $null; $env = $null; $caseId = $null
try {
  $project = Post "$base/api/platform/projects" @{ name = $tag }
  $dir = Post "$base/api/platform/case-directories" @{ projectId = $project.id; name = '集成验证目录' }
  $login = Post "$base/api/platform/login-methods" @{ projectId = $project.id; type = 'local'; name = 'local登录-probe-env'; roleName = 'probe-env'; loginUrl = 'http://localhost:3000/#/login'; username = 'probe-env'; password = 'probe-pass' }

  # 1. 新建执行环境（与插件 ensureEnvironmentId 发出的请求体一致）
  $env = Post "$base/api/platform/environments" @{ projectId = $project.id; name = 'UAT-集成验证'; baseUrl = 'http://localhost:3000'; defaultLoginMethodId = $login.id }
  Check 'I1 新建执行环境返回 id、名称、地址' ($env.id -and (U $env.name) -eq 'UAT-集成验证' -and $env.baseUrl -eq 'http://localhost:3000') ($env | ConvertTo-Json -Compress)
  $list = @(Invoke-RestMethod -Method Get -Uri "$base/api/platform/environments?projectId=$($project.id)" -Headers $script:h)
  $found = $list | Where-Object { $_.id -eq $env.id }
  Check 'I2 环境列表能查到新环境（名称正确），默认登录账户已保存' ($found -and (U $found.name) -eq 'UAT-集成验证' -and $found.defaultLoginMethodId -eq $login.id) ($found | ConvertTo-Json -Compress)

  # 反例：名称为空 → 400
  $status = 0
  try { $null = Post "$base/api/platform/environments" @{ projectId = $project.id; name = ''; baseUrl = 'http://localhost:3000' } } catch { $status = [int]$_.Exception.Response.StatusCode }
  Check 'I3 环境名称为空时接口拒绝（400）' ($status -eq 400) $status

  # 2. 选环境生成用例：不带 loginMethodId / targetUrl
  $resp = Post "$base/api/platform/execute/create-and-execute" @{ projectId = $project.id; directoryId = $dir.id; environmentId = $env.id; name = '集成验证-选环境'; nlp = '点击登录'; deepLocate = $true }
  Check 'I4 带执行环境、不带登录方式与测试网址时可创建用例' ($resp.caseId) ($resp | ConvertTo-Json -Compress)
  $caseId = $resp.caseId
  $case = Invoke-RestMethod -Method Get -Uri "$base/api/platform/cases/$caseId" -Headers $script:h
  # 登录方式不写死在用例上：用例只保存执行环境，执行时由平台解析环境的默认登录账户
  Check 'I5 用例保存了执行环境，未带测试网址时网址为空、登录方式不写死在用例上' ($case.environmentId -eq $env.id -and [string]::IsNullOrEmpty($case.url) -and [string]::IsNullOrEmpty($case.loginMethodId)) ($case | Select-Object environmentId, loginMethodId, url | ConvertTo-Json -Compress)

  # 3. 不选环境、不带登录方式：不触发环境回退（登录方式为空）
  $resp2 = Post "$base/api/platform/execute/create-and-execute" @{ projectId = $project.id; directoryId = $dir.id; name = '集成验证-不选环境'; nlp = '点击登录'; targetUrl = 'http://localhost:3000' }
  $case2Id = $resp2.caseId
  $case2 = Invoke-RestMethod -Method Get -Uri "$base/api/platform/cases/$case2Id" -Headers $script:h
  Check 'I6 不选环境时测试网址落库、登录方式不被环境的默认账户覆盖' ($case2.url -eq 'http://localhost:3000' -and [string]::IsNullOrEmpty($case2.loginMethodId)) ($case2 | Select-Object environmentId, loginMethodId, url | ConvertTo-Json -Compress)

  # 4. 执行链路：引擎状态可查询（引擎离线时平台返回 success=false 的提示）
  if ($resp.executionId) {
    Start-Sleep -Seconds 3
    try {
      $st = Invoke-RestMethod -Method Get -Uri "http://localhost:3001/execute/$($resp.executionId)/status" -TimeoutSec 10
      Check 'I7 执行引擎可查到这次执行' ($st.status) ($st | Select-Object status, error | ConvertTo-Json -Compress)
    } catch { Check 'I7 执行引擎可查到这次执行' $false $_.Exception.Message }
  } else {
    Check 'I7 执行引擎可查到这次执行' $false ('未返回 executionId：' + ($resp | ConvertTo-Json -Compress))
  }

  # 清理
  foreach ($id in @($case2Id, $caseId)) { if ($id) { try { Delete "$base/api/platform/cases/$id" } catch {} } }
  if ($env) { Delete "$base/api/platform/environments/$($env.id)" }
  if ($login) { Delete "$base/api/platform/login-methods/$($login.id)" }
  if ($dir) { try { Delete "$base/api/platform/case-directories/$($dir.id)" } catch {} }
  $after = @(Invoke-RestMethod -Method Get -Uri "$base/api/platform/environments?projectId=$($project.id)" -Headers $script:h)
  Check 'I8 清理后环境列表不再包含验证环境' (-not ($after | Where-Object { $_.id -eq $env.id })) ''
} catch {
  $body = ''
  try { $stream = $_.Exception.Response.GetResponseStream(); $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8); $body = $reader.ReadToEnd() } catch {}
  Check '脚本执行出错' $false ($_.Exception.Message + ' ' + $body)
  foreach ($id in @($caseId)) { if ($id) { try { Delete "$base/api/platform/cases/$id" } catch {} } }
  if ($env) { try { Delete "$base/api/platform/environments/$($env.id)" } catch {} }
  if ($login) { try { Delete "$base/api/platform/login-methods/$($login.id)" } catch {} }
} finally {
  if ($project) { try { Delete "$base/api/platform/projects/$($project.id)" } catch {} }
}
$failed = @($script:results | Where-Object { -not $_.ok }).Count
Write-Output ("`n{0}/{1} passed" -f ($script:results.Count - $failed), $script:results.Count)
exit $(if ($failed) { 1 } else { 0 })
