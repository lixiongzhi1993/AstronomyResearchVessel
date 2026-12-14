# Keep the original Windows entry point. See docs/voice/objects for editable sources.
$ErrorActionPreference = 'Stop'
python -X utf8 "$PSScriptRoot/build.py" @args
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
