import type { NextConfig } from "next";

const apiBaseUrl = process.env.API_PROXY_ORIGIN ?? "http://backend:8080";

const nextConfig: NextConfig = {
  output: "standalone",
  poweredByHeader: false,
  /**
   * Same-origin /api proxy (M2 setup flow): browser requests hit this Next
   * origin and are rewritten to the backend, so the bearer token never
   * crosses origins and no cross-origin URL can ever carry it. The target
   * is the compose-internal backend service; local dev overrides it with
   * API_PROXY_ORIGIN=http://localhost:8080.
   */
  async rewrites() {
    return [
      { source: "/api/v1/:path*", destination: `${apiBaseUrl}/api/v1/:path*` },
    ];
  },
};

export default nextConfig;

