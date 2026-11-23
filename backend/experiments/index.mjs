// The companion's experiments registry: one line per experiment (see docs/implementation.md#experiments).
// Each module returns { id, handle(req, res, ctx) } and owns the routes under /v1/experiments/<id>/. Deleting a
// module and its line here removes it completely; nothing else in the companion refers to it.
import { hermes } from './hermes.mjs';

export function createExperiments(config = {}) {
  return [
    hermes(config.hermes),
  ];
}
