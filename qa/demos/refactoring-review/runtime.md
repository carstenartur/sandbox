# Reproduce the Sandbox 1.3.12 encoding review

Use Linux x86-64, Bash, curl, tar and sha256sum. The accompanying script downloads the [released CLI archive](https://github.com/carstenartur/sandbox/releases/tag/v1.3.12) and the [Docker build files](https://github.com/carstenartur/sandbox/tree/55729e775c58bf67d32bfdcd73fcfb1f24ac7277/sandbox_cleanup_docker), checks their SHA-256 values and works in a temporary directory. Allow about 1 GB of temporary space for the archive and extracted files. Each invocation fetches a fresh copy.

## What changes in the Java file?

Set `JAVA_HOME` to a JDK 25 installation. Eclipse SWT needs GTK 3 and a display. For a headless machine with Xvfb and xauth, run

```bash
xvfb-run -a bash sandbox-1.3.12.sh check
```

On a desktop with a working display, run `bash sandbox-1.3.12.sh check`. The script uses the release's [Eclipse example](https://github.com/carstenartur/sandbox/tree/55729e775c58bf67d32bfdcd73fcfb1f24ac7277/examples/cleanup-review/eclipse) and the review action's conservative encoding profile. It compiles the example with `javac --release 11` before and after the edit. Both executions must print `2:1`. The expected diff adds one import and replaces two calls to `Charset.forName` with `StandardCharsets.UTF_8` and `StandardCharsets.ISO_8859_1`. The script checks the resulting source and compares the Eclipse metadata byte for byte.

## How can a workflow use the released binary?

`bash sandbox-1.3.12.sh prepare` checks the build inputs without Docker. With Docker available, run the following command on the same runner that will invoke the action.

```bash
bash sandbox-1.3.12.sh build
```

This creates the local tag `sandbox-cleanup:1.3.12`, prints its image ID and runs the container's help command. It does not publish an image. The Dockerfile uses a versioned Temurin base tag and installs distribution packages, so image IDs may vary across builds.

In the [example workflow](https://github.com/carstenartur/sandbox/blob/55729e775c58bf67d32bfdcd73fcfb1f24ac7277/examples/cleanup-review/eclipse/.github/workflows/cleanup.yml), keep the checkout, permissions, PR guards and Java setup. Run the build step from a trusted copy of this script, outside the PR checkout. Then replace the last step with the following.

```yaml
- uses: carstenartur/sandbox/.github/actions/cleanup-review@55729e775c58bf67d32bfdcd73fcfb1f24ac7277
  env:
    SANDBOX_CLEANUP_SKIP_PULL: "true"
  with:
    image: sandbox-cleanup:1.3.12
    github-token: ${{ secrets.GITHUB_TOKEN }}
    base-sha: ${{ github.event.pull_request.base.sha }}
    head-sha: ${{ github.event.pull_request.head.sha }}
    java-home: ${{ env.JAVA_HOME }}
```

The [review runner](https://github.com/carstenartur/sandbox/blob/55729e775c58bf67d32bfdcd73fcfb1f24ac7277/.github/actions/cleanup-review/run-cleanup-review.sh#L319-L375) accepts the local tag and skips the explicit pull. Keep both steps on the same Docker daemon. The action can post a review and create a cleanup branch. For a local-only check use the first command above.

The action expects an existing Eclipse Java project. It reuses `.project`, `.classpath` and `.settings` and does not import projects from Maven or Gradle build files alone.

## Verification scope

On 30 December 2026 the standalone check passed with Temurin 25.0.5.1 and Xvfb. The CLI report recorded version 1.3.12, one file processed, one file changed and zero cleanup errors. Eclipse also logged shutdown messages, including a PDE bundle error on one run. The process exited successfully and the source, output and metadata checks passed.

A separate local test ran the release's review script with a wrapper forwarding the generated command to the CLI. The script selected the local image name and issued no pull. The container build and the hosted GitHub workflow remain untested.
