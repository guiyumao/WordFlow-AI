param([switch]$Full)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$state=Join-Path $root 'outputs\scene-batch-work'
$runtime=Join-Path $state 'runtime'
$model=Join-Path $runtime 'wordflow-qwen-verified.gguf'
$server=Join-Path $runtime 'llama-server.exe'
if(!(Test-Path -LiteralPath $model) -or (Get-Item -LiteralPath $model).Length -ne 2497281120){
    throw 'Missing complete local model file'
}
if((Get-FileHash -LiteralPath $model).Hash -ne '3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597'){
    throw 'Model checksum mismatch'
}
if(Get-NetTCPConnection -LocalPort 18347 -State Listen -ErrorAction SilentlyContinue){
    throw 'Refusing to reuse an unknown listener on port 18347'
}
$serverOut=Join-Path $state 'server.out.log'
$serverErr=Join-Path $state 'server.err.log'
$srv=@{FilePath=$server;ArgumentList=@('-m',('"' + $model + '"'),'--device','Vulkan0','--n-gpu-layers','99','-c','8192',
             '--parallel','1','--host','127.0.0.1','--port','18347','--alias','wordflow-local','--no-webui')
       WindowStyle='Hidden';PassThru=$true;RedirectStandardOutput=$serverOut;RedirectStandardError=$serverErr}
$process=Start-Process @srv
try {
    $ok=$false
    for($i=0;$i -lt 90;$i++){
        if($process.HasExited){throw "Local model process exited; see server.err.log"}
        try {$r=Invoke-RestMethod 'http://127.0.0.1:18347/health' -TimeoutSec 2; if($r.status -eq 'ok'){$ok=$true;break}}catch{}
        Start-Sleep -Seconds 1
    }
    if(!$ok){throw 'Local model did not become ready'}
    Set-Location -LiteralPath $root
    $env:PYTHONIOENCODING='utf-8'
    $params=@('tools/local_scene_pack.py','--batch-size','5')
    if(!$Full){$params+='--pilot'}
    $name=if($Full){'batch'}else{'pilot'}
    $py=(Get-Command python.exe).Source
    $job=@{FilePath=$py;ArgumentList=$params;WindowStyle='Hidden';PassThru=$true
           RedirectStandardOutput=(Join-Path $state ($name+'.out.log'))
           RedirectStandardError=(Join-Path $state ($name+'.err.log'))}
    $worker=Start-Process @job
    @{worker=$worker.Id;server=$process.Id;mode=$name;started=(Get-Date).ToString('o')} | ConvertTo-Json |
        Set-Content -LiteralPath (Join-Path $state 'run-processes.json') -Encoding utf8NoBOM
    $worker.WaitForExit()
    if($worker.ExitCode -ne 0){throw "Local worker exit $($worker.ExitCode)"}
} finally {
    if(!$process.HasExited){Stop-Process -Id $process.Id}
}
