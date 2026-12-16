// sql.js carries Node-only requires (fs, path, crypto) it never calls in a worker.
config.resolve = config.resolve || {};
config.resolve.fallback = Object.assign({}, config.resolve.fallback, { fs: false, path: false, crypto: false });
