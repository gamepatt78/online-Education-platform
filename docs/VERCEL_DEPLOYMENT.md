# Vercel deployment

Keep the current production frontend unchanged during staging. Once the separately approved Render Spring service is healthy, run the static export from the repository root.

    node deploy/prepare-vercel.js <verified-render-https-origin> <new-output-directory>

Use the resulting directory as a Vercel Hobby preview. The export supplies same-origin API rewrites and leaves frontend credentials out of the artifact. Set the backend's CORS allowlist to the actual preview origin. Check static assets, navigation, role login, authorization headers, writes, cold start and mobile workflows. Do not automatically retry POST requests after uncertain timeouts. Change the production frontend only after approval and after recording the previous working Vercel deployment.
