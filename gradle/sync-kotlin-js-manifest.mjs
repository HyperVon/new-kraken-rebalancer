import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';

const readJson = (path) => JSON.parse(readFileSync(path, 'utf8'));
const generated = readJson('build/js/package.json');
const workspaces = generated.workspaces.map((path) => readJson(`build/js/${path}/package.json`));
const root = {
    name: 'kraken-rebalancer-kotlin-js',
    private: true,
    description: 'Dependabot manifest generated from the Kotlin/JS Gradle workspaces',
    packageManager: 'yarn@1.22.22',
    // Yarn Classic only applies resolutions to these dependencies when they are in a workspace.
    workspaces: ['gradle-workspace'],
    resolutions: generated.resolutions,
};
const manifest = { name: 'kraken-rebalancer-kotlin-js-dependencies', version: '0.0.0', private: true };

for (const group of ['dependencies', 'devDependencies', 'optionalDependencies', 'peerDependencies']) {
    const dependencies = new Map();
    for (const workspace of [generated, ...workspaces]) {
        for (const [name, requirement] of Object.entries(workspace[group] ?? {})) {
            if (dependencies.has(name) && dependencies.get(name) !== requirement) {
                throw new Error(`Cannot represent conflicting ${group} versions of ${name}`);
            }
            dependencies.set(name, requirement);
        }
    }
    if (dependencies.size > 0) {
        const entries = [...dependencies.keys()].sort().map((name) => [name, dependencies.get(name)]);
        manifest[group] = Object.fromEntries(entries);
    }
}
const manifests = {
    'kotlin-js-store/package.json': root,
    'kotlin-js-store/gradle-workspace/package.json': manifest,
};
const check = process.argv.includes('--check');
if (!check) {
    mkdirSync('kotlin-js-store/gradle-workspace', { recursive: true });
}
for (const [path, value] of Object.entries(manifests)) {
    const contents = `${JSON.stringify(value, null, 2)}\n`;
    if (check) {
        if (readFileSync(path, 'utf8') !== contents) {
            throw new Error(`Run node gradle/sync-kotlin-js-manifest.mjs to regenerate ${path}`);
        }
    } else {
        writeFileSync(path, contents);
    }
}
