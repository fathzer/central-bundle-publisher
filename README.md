# sync4j-deployement

Publishes several sync4j artifacts to Maven Central as **a single deployment**, while each project keeps its own repository.

## Usage

Requirements: Java 17+, Maven, GPG, and the projects cloned next to this repository.

```bash
java Deploy.java
```

Then open the URL printed in the console.

1. Select the projects to publish and click **Construire**. Each one is built with `mvn clean deploy -DskipPublishing=true`,
   in dependency order: artifacts are signed and bundled, nothing is uploaded. The bundles are merged into `target/bundle.zip`.
2. Click **Envoyer à Central**. The merged bundle is uploaded in one request.
   Unless automatic publishing is checked, validate the deployment in the [Central Portal](https://central.sonatype.com/publishing/deployments).

The list of projects and the options are in [deploy.properties](deploy.properties).

## Notes

- The sources of the local directories are published, as they are: check the branch and the uncommitted changes shown in the page.
- The build also installs the artifacts in the local Maven repository (`~/.m2`).
- GPG asks for the passphrase through its usual agent (pinentry).
- The server only listens on 127.0.0.1 and requires the token of the printed URL.
- `sync4j` and `sync4j-test-utils` depend on each other (`sync4j` only for its tests). `sync4j` is built first, so
  the `sync4j-test-utils` version it references must already be in the local Maven repository or on Central.
