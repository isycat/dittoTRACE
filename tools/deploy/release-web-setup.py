"""Lets this repository's release tags deploy the web app to Firebase Hosting with no key stored, and tells GitHub
where to deploy. Run once by the account that owns the Google Cloud project, signed in to gcloud; running it again
changes nothing that is already there.

    python tools/deploy/release-web-setup.py             a release tag deploys the live site (build.yml)
    python tools/deploy/release-web-setup.py --preview   a push to main deploys the preview site (build.yml)

The project and the site come from hosting.local.properties (googleProject=, hostingSite=), as for `gradlew deployApp`; the
preview's site is previewSite= there, or the live one's name with -preview after it. The site is added to the project. GitHub's own token for a run of that
one workflow, on a tag release-<x.y.z> or a push to main, is exchanged for a service account's that holds Firebase
Hosting Admin and the right to have its calls counted against the project, and no other role. The two have an account and
a pool each, so a push to main can never sign in as the release. The three secrets the workflow reads are set with
GitHub's gh where it is signed in, else printed to be set by hand.
"""
import json
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROLES = ("roles/firebasehosting.admin", "roles/serviceusage.serviceUsageConsumer")
PREVIEW = "--preview" in sys.argv[1:]
if PREVIEW:
    POOL, PROVIDER, ACCOUNT, SHOWN = "github-preview", "dittotrace-preview", "trace-preview", "dittoTRACE preview from GitHub"
    WHEN, WORKFLOW = "assertion.event_name == 'push' && assertion.ref == 'refs/heads/main'", "build.yml"
    SECRETS = ("PREVIEW_WORKLOAD_IDENTITY_PROVIDER", "PREVIEW_SERVICE_ACCOUNT", "PREVIEW_SITE")
else:
    POOL, PROVIDER, ACCOUNT, SHOWN = "github", "dittotrace-release", "trace-release", "dittoTRACE release from GitHub"
    WHEN, WORKFLOW = "assertion.ref_type == 'tag' && assertion.ref.startsWith('refs/tags/release-')", "build.yml"
    SECRETS = ("GCP_WORKLOAD_IDENTITY_PROVIDER", "GCP_SERVICE_ACCOUNT", "HOSTING_SITE")

def repository():
    """This checkout's repository on GitHub: its name, and its number, which no other repository can take over."""
    origin = subprocess.run(["git", "-C", str(Path(__file__).parent), "remote", "get-url", "origin"],
                            capture_output=True, text=True, check=True).stdout.strip()
    name = "/".join(origin.removesuffix(".git").replace(":", "/").split("/")[-2:])
    with urllib.request.urlopen(f"https://api.github.com/repos/{name}") as answer:
        return name, str(json.load(answer)["id"])


def settings():
    file = Path(__file__).resolve().parents[2] / "hosting.local.properties"
    lines = (line.split("=", 1) for line in file.read_text().splitlines() if "=" in line and not line.startswith("#"))
    return {name.strip(): value.strip() for name, value in lines}


def gcloud(*arguments, check=True):
    ran = subprocess.run([shutil.which("gcloud") or "gcloud", *arguments, "--quiet"], capture_output=True, text=True)
    if check and ran.returncode:
        raise SystemExit(f"gcloud {' '.join(arguments[:3])}: {ran.stderr}")
    return ran.stdout.strip() if not ran.returncode else None


def add_site(project, site):
    """Adds the Hosting site to the project; one that is there already is fine."""
    request = urllib.request.Request(
        f"https://firebasehosting.googleapis.com/v1beta1/projects/{project}/sites?siteId={site}", b"{}", method="POST",
        headers={"Authorization": f"Bearer {gcloud('auth', 'print-access-token')}", "x-goog-user-project": project,
                 "Content-Type": "application/json"})
    try:
        urllib.request.urlopen(request).close()
        return
    except urllib.error.HTTPError as refused:
        said = refused.read().decode()
        request.method, request.data = "GET", None
        request.full_url = f"https://firebasehosting.googleapis.com/v1beta1/projects/{project}/sites/{site}"
        if refused.code != 409:
            raise SystemExit(f"Hosting did not add the site: {said}")
    try:
        with urllib.request.urlopen(request) as answer:
            json.load(answer)
    except urllib.error.HTTPError as refused:
        raise SystemExit("The site's name is taken by another project: say another in hosting.local.properties") from refused


def main():
    kept = settings()
    name_on_github, number_on_github = repository()
    condition = (
        f"assertion.repository_id == '{number_on_github}' && {WHEN} && "
        f"assertion.workflow_ref.contains('/.github/workflows/{WORKFLOW}@')"
    )
    project, site = kept["googleProject"], kept["hostingSite"]
    if PREVIEW:
        site = kept.get("previewSite") or f"{site}-preview"
    add_site(project, site)
    here = f"--project={project}"
    gcloud("services", "enable", "iam.googleapis.com", "iamcredentials.googleapis.com", "sts.googleapis.com", here)
    member = f"{ACCOUNT}@{project}.iam.gserviceaccount.com"
    if gcloud("iam", "service-accounts", "describe", member, here, check=False) is None:
        gcloud("iam", "service-accounts", "create", ACCOUNT, f"--display-name={SHOWN}", here)
        time.sleep(10)  # Google takes a moment to know a new account
    for role in ROLES:
        gcloud("projects", "add-iam-policy-binding", project, f"--member=serviceAccount:{member}", f"--role={role}",
               "--condition=None")
    pool = (f"--workload-identity-pool={POOL}", "--location=global", here)
    if gcloud("iam", "workload-identity-pools", "describe", POOL, "--location=global", here, check=False) is None:
        gcloud("iam", "workload-identity-pools", "create", POOL, "--location=global", here)
    if gcloud("iam", "workload-identity-pools", "providers", "describe", PROVIDER, *pool, check=False) is None:
        gcloud("iam", "workload-identity-pools", "providers", "create-oidc", PROVIDER, *pool,
               "--issuer-uri=https://token.actions.githubusercontent.com",
               "--attribute-mapping=google.subject=assertion.sub,attribute.repository_id=assertion.repository_id",
               f"--attribute-condition={condition}")
    number = gcloud("projects", "describe", project, "--format=value(projectNumber)")
    pools = f"projects/{number}/locations/global/workloadIdentityPools/{POOL}"
    gcloud("iam", "service-accounts", "add-iam-policy-binding", member, here, "--role=roles/iam.workloadIdentityUser",
           f"--member=principalSet://iam.googleapis.com/{pools}/attribute.repository_id/{number_on_github}")
    secrets = dict(zip(SECRETS, (f"{pools}/providers/{PROVIDER}", member, site)))
    gh = shutil.which("gh")
    for name, value in secrets.items():
        done = gh and subprocess.run([gh, "secret", "set", name, "--repo", name_on_github], input=value, text=True).returncode == 0
        print(f"{name}: set on GitHub" if done else f"{name}={value}")


main()
