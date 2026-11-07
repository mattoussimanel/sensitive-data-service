# Bruno collection

Requests that document and check the API: success, refusals and failures. They need the service on
`http://localhost:8080` (`docker compose up -d`), and use the fictitious files of the test set.

- With the Bruno application: open this folder as a collection, choose the `local` environment.
- On the command line: `cd bruno && npx @usebruno/cli run --env local`

The `apiKey` variable is declared **secret and empty**: never put a real key in this folder. It is only
needed if the service was started with `API_KEY`.

Requests 03 to 05 use `detectors=rules` so their result does not depend on the NER container or on an
LLM key.
