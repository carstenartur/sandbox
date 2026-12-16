# Citation

If you use **Sandbox**, please cite the archived software release and the repository.

## Preferred citation

Carsten Hammer. **Sandbox**. 2026. Software. GitHub repository: https://github.com/carstenartur/sandbox

When a Zenodo DOI is minted for a release, prefer the Zenodo citation shown on the release page and keep the GitHub repository URL as the code source.

## BibTeX template

```bibtex
@software{hammer_sandbox_2026,
  author       = {Hammer, Carsten},
  title        = {Sandbox},
  publisher    = {GitHub and Zenodo},
  url          = {https://github.com/carstenartur/sandbox},
  license      = {EPL-2.0}
}
```

## Author identifier

Carsten Hammer's ORCID iD is https://orcid.org/0009-0005-1047-6381.

## What to cite

- Cite the Zenodo DOI for stable archival reference once available.
- Cite the GitHub repository when referring to the active development version.
- Cite specific commits or release tags when reproducibility depends on the exact implementation state.

## Archived releases and related work

Use the [project DOI](https://doi.org/10.5281/zenodo.20941683) for all versions. For reproducibility cite the release used, for example [Sandbox 1.3.12](https://doi.org/10.5281/zenodo.25217407).

The optional Mathematics Cleanup in Sandbox 1.3.12 embeds the [Regelsuche 0.5.5](https://doi.org/10.5281/zenodo.25141550) optimization SDK.

## Release verification

Run `./mvnw -f .github/citation/pom.xml test` from the repository root. The check uses reviewed identifiers offline. When changing a dependency or citation, verify its version on Zenodo, then update the Maven test, both citation files, README and .zenodo.json together. Keep historical references tied to their original versions. After publication check the new version DOI before adding it to the archive list.
