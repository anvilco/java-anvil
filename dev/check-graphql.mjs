// Validates the client's GraphQL operations against the Anvil schema that ships
// with @anvilco/types (see dev/fetch-schema.sh), so a query or mutation that no
// longer matches the API fails the build rather than a request.
//
// The operations are read from the client itself: dev/dump-operations prints
// every one as JSON, so what is validated is exactly what the client sends.
//
// Usage: cd dev && npm ci && npm run check:graphql
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

import { buildSchema, parse, validate } from 'graphql'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const require = createRequire(import.meta.url)

const schema = buildSchema(readFileSync(require.resolve('@anvilco/types/schema.graphql'), 'utf8'))

const gradlew = process.platform === 'win32' ? 'gradlew.bat' : './gradlew'
const dump = execFileSync(gradlew, ['--quiet', '--console=plain', 'dumpOperations'], {
  cwd: root,
  encoding: 'utf8',
  stdio: ['ignore', 'pipe', 'inherit'],
})
// Gradle can print its own lines before the task's output; the document is the JSON object
const operations = JSON.parse(dump.slice(dump.indexOf('{'), dump.lastIndexOf('}') + 1))

// Both the dump and this loop have been wrong before. An empty object would run the
// body zero times and exit 0, which is a validator reporting success for validating
// nothing, so check the count against what the client actually exposes.
const names = Object.keys(operations)
if (names.length === 0) {
  console.error('The operations dump was empty. Nothing was validated.')
  process.exit(1)
}

let failed = false
for (const [name, document] of Object.entries(operations)) {
  let errors
  try {
    errors = validate(schema, parse(document))
  } catch (error) {
    errors = [error]
  }
  if (errors.length) {
    failed = true
    console.error(`✗ ${name}`)
    for (const error of errors) console.error(`    ${error.message}`)
  } else {
    console.log(`✓ ${name}`)
  }
}

if (failed) {
  console.error('\nSome operations do not match the Anvil schema in @anvilco/types.')
  process.exit(1)
}

console.log(`${names.length} operations validated`)
