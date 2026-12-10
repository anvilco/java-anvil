// Checks that every type, method and constant named in the README's Java blocks
// exists in the client. The examples and the test client are compiled by the
// build, so the README is the one place that can drift silently.
//
// Reads the sources rather than the compiled classes, so it needs no build.
//
// Usage: cd dev && npm ci && npm run check:docs
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const SRC = path.join(root, 'src', 'main', 'java')

// Names from the JDK, or locals a snippet declares itself, rather than from this library
const KNOWN_OUTSIDE = new Set([
  'builder', 'build', 'write', 'of', 'get', 'put', 'getenv', 'newBuilder', 'ofSeconds',
  'ofMillis', 'println', 'getMessage', 'singletonMap', 'asList', 'copyOf', 'readAllBytes',
  'Map', 'Path', 'Paths', 'Files', 'Duration', 'System', 'String', 'InputStream', 'Arrays', 'List',
  'Collections', 'LinkedHashMap', 'Integer', 'Boolean', 'Object', 'IllegalArgumentException',
  'RuntimeException', 'Exception',
])

function javaFiles (dir) {
  return readdirSync(dir).flatMap((entry) => {
    const full = path.join(dir, entry)
    if (statSync(full).isDirectory()) return javaFiles(full)
    return entry.endsWith('.java') ? [full] : []
  })
}

const methods = new Set()
const types = new Set()
const constants = new Set()
for (const file of javaFiles(SRC)) {
  const source = readFileSync(file, 'utf8')
  types.add(path.basename(file, '.java'))
  for (const [, name] of source.matchAll(/^\s*public\s+(?:static\s+)?(?:final\s+)?[\w.<>,\[\]? ]+\s+(\w+)\s*\(/gm)) {
    methods.add(name)
  }
  for (const [, name] of source.matchAll(/^\s*public\s+static\s+final\s+[\w.<>,\[\]? ]+\s+([A-Z][A-Z0-9_]*)\s*=/gm)) {
    constants.add(name)
  }
}

const readme = readFileSync(path.join(root, 'README.md'), 'utf8')
const blocks = [...readme.matchAll(/```java\n([\s\S]*?)```/g)].map(([, block]) => block)
if (blocks.length === 0) {
  console.error('No java blocks found in README.md')
  process.exit(1)
}

const problems = []
let checked = 0
blocks.forEach((block, index) => {
  const at = `block ${index + 1}`
  for (const [, name] of block.matchAll(/\.([a-zA-Z]\w*)\s*\(/g)) {
    checked++
    if (!methods.has(name) && !KNOWN_OUTSIDE.has(name)) {
      problems.push(`${at}: .${name}() is not a method this library declares`)
    }
  }
  for (const [, name] of block.matchAll(/\bnew ([A-Z]\w*)\s*\(/g)) {
    checked++
    if (!types.has(name) && !KNOWN_OUTSIDE.has(name)) {
      problems.push(`${at}: new ${name}() is not a type this library declares`)
    }
  }
  for (const [, owner, name] of block.matchAll(/\b([A-Z]\w*)\.([A-Z][A-Z0-9_]*)\b/g)) {
    checked++
    if (!constants.has(name)) {
      problems.push(`${at}: ${owner}.${name} is not a constant this library declares`)
    }
  }
  for (const [, name] of block.matchAll(/catch \((\w+)/g)) {
    checked++
    if (!types.has(name) && !KNOWN_OUTSIDE.has(name)) {
      problems.push(`${at}: ${name} is not a type this library declares`)
    }
  }
})

// A release bumps gradle.properties, but the version also appears by hand in the README's
// three dependency snippets and in the install command the marketing site renders. Those
// are documented in CONTRIBUTING as a manual step, and a manual step gets forgotten, so
// they are checked here: a README advertising a version nobody can resolve is worse than
// most of what this script catches.
const version = readFileSync(path.join(root, 'gradle.properties'), 'utf8')
  .match(/^version=(.+)$/m)?.[1]?.trim()
if (!version) {
  console.error('gradle.properties has no version= line')
  process.exit(1)
}
for (const file of ['README.md', path.join('.anvil', 'metadata.yml')]) {
  readFileSync(path.join(root, file), 'utf8').split('\n').forEach((line, index) => {
    // Only lines naming this artifact, so a changelog or an unrelated version is left alone
    if (!/com\.useanvil|java-anvil/.test(line) && !/<version>/.test(line)) return
    for (const [, found] of line.matchAll(/(\d+\.\d+\.\d+)/g)) {
      checked++
      if (found !== version) {
        problems.push(`${file}:${index + 1}: names ${found}, but gradle.properties says ${version}`)
      }
    }
  })
}

// The Java floor is stated in three places and meant by one. `javaRelease` in build.gradle
// is what actually compiles the library; the other two only tell people about it, and a README
// promising Java 11 for a jar built at 17 is a support ticket rather than a build failure.
//
// .java-version is deliberately NOT one of them: it is the JDK that runs the build, which
// Gradle 9 requires to be 17 or newer, so it is checked against that instead.
const javaRelease = readFileSync(path.join(root, 'build.gradle'), 'utf8')
  .match(/^\s*javaRelease = (\d+)$/m)?.[1]
if (!javaRelease) {
  console.error('build.gradle has no javaRelease')
  process.exit(1)
}
for (const [file, pattern] of [['README.md', /Requires Java (\d+) or later/],
  [path.join('.anvil', 'metadata.yml'), /requirements: Java (\d+) or later/]]) {
  const found = readFileSync(path.join(root, file), 'utf8').match(pattern)
  checked++
  if (!found) {
    problems.push(`${file}: does not say which Java it needs, so nothing holds it to build.gradle`)
  } else if (found[1] !== javaRelease) {
    problems.push(`${file}: says Java ${found[1]}, but build.gradle compiles for ${javaRelease}`)
  }
}

const buildJdk = readFileSync(path.join(root, '.java-version'), 'utf8').trim()
checked++
if (!/^\d+$/.test(buildJdk) || Number(buildJdk) < 17) {
  problems.push(`.java-version is ${buildJdk}, and Gradle 9 will not run on anything below 17`)
}

console.log(`${blocks.length} java blocks, ${checked} references checked, version ${version}, Java ${javaRelease}`)
for (const problem of new Set(problems)) console.error(`  ${problem}`)
if (problems.length) {
  console.error('\nThe docs disagree with the client: a name it does not have, or a stale version.')
  process.exit(1)
}
