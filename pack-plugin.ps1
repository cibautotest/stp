# 打包 Chrome 插件：测试用例可视化插件-v1.92 -> frontend/public/plugin/midscene-extension.zip
# 压缩包内保留顶层目录「测试用例可视化插件-v1.92」，与手动压缩该目录的结构一致；不包含单测目录 tests。
# 文件名含中文，脚本文件必须带 UTF-8 BOM（Windows PowerShell 5.1 才能正确解析）。
# 运行：powershell -NoProfile -ExecutionPolicy Bypass -File pack-plugin.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$name = '测试用例可视化插件-v1.92'
$source = Join-Path $root $name
$target = Join-Path $root 'frontend\public\plugin\midscene-extension.zip'

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
if (Test-Path $target) { Remove-Item $target -Force }
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null

$zip = [System.IO.Compression.ZipFile]::Open($target, [System.IO.Compression.ZipArchiveMode]::Create)
try {
  Get-ChildItem -Path $source -Recurse -File | Where-Object {
    $relative = $_.FullName.Substring($source.Length + 1).Replace('\', '/')
    -not $relative.StartsWith('tests/') -and -not $relative.StartsWith('.')
  } | ForEach-Object {
    $relative = $_.FullName.Substring($source.Length + 1).Replace('\', '/')
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $_.FullName, ($name + '/' + $relative), [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
  }
} finally {
  $zip.Dispose()
}

# 校验：包内每个文件都能在源目录找到，且数量一致
$check = [System.IO.Compression.ZipFile]::OpenRead($target)
try {
  $entries = @($check.Entries | Where-Object { $_.Name -ne '' })
  $files = @(Get-ChildItem -Path $source -Recurse -File | Where-Object {
    $relative = $_.FullName.Substring($source.Length + 1).Replace('\', '/')
    -not $relative.StartsWith('tests/') -and -not $relative.StartsWith('.')
  })
  $manifest = $check.GetEntry("$name/manifest.json")
  if ($entries.Count -ne $files.Count) { throw "打包文件数不一致：压缩包 $($entries.Count)，源目录 $($files.Count)" }
  if (-not $manifest) { throw '压缩包里没有 manifest.json' }
} finally {
  $check.Dispose()
}
Write-Output ("已生成 {0}（{1} 个文件，{2:N0} KB）" -f $target, $files.Count, ((Get-Item $target).Length / 1KB))
