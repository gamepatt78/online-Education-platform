# Vercel Hobby preview

Keep the current production frontend unchanged. The frontend is a static export; it contains no backend credentials. The generated `vercel.json` routes `/api/*` and the supported legacy aliases to the approved Render HTTPS origin.

After the separate Render deployment approval, use the actual HTTPS origin assigned by Render. From a Windows PowerShell terminal:

    $release = 'C:\Users\rainc\AppData\Local\Temp\learnspace-release-f2c8a435'
    $backendOrigin = Read-Host 'Verified Render HTTPS origin (origin only, no path)'
    $output = Join-Path $env:TEMP ('learnspace-vercel-preview-' + [guid]::NewGuid().ToString('N'))
    node (Join-Path $release 'deploy\prepare-vercel.js') $backendOrigin $output

The generator rejects non-HTTPS URLs, credentials, paths, and trailing slashes. It writes the static frontend and same-origin rewrites into a new TEMP directory; the command does not log in to Vercel or deploy.

For a separately approved Hobby preview, deploy that generated directory as a preview (do not use `--prod`) and verify the preview URL before adding that exact origin to Render's `CORS_ALLOWED_ORIGINS`. The Vercel project must use the generated directory as its static project root/output; do not point it at the production frontend or change production routing. Verify assets, navigation, role login, authorization headers, writes, cold-start behavior, and mobile layouts. Do not automatically retry POST requests after uncertain timeouts.

The Render HTTPS origin does not exist until the separate backend deployment is approved and completed, so the final `vercel.json` target and preview are not yet generated. No Vercel project setting or deployment has been changed.
