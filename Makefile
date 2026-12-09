.PHONY: verify verify-modrinth verify-curseforge release-bundle release-draft \
        release-modrinth release-curseforge

verify: verify-modrinth verify-curseforge
	./gradlew check jar

verify-modrinth:
	bash scripts/verify-release-modrinth.sh

verify-curseforge:
	bash scripts/verify-release-curseforge.sh

release-bundle:
	bash scripts/release-bundle.sh

release-draft:
	bash scripts/release-draft.sh

release-modrinth:
	bash scripts/release-modrinth.sh

release-curseforge:
	bash scripts/release-curseforge.sh
