declare module "scalajs:server.js" {
  export function acceptClientHints(response: Response): Response;
  export function deliverActivities(batch: MessageBatch, env: unknown): Promise<void>;
  export function notFoundHandler(c: import("hono").Context): Response;
  export function redirectToHttps(request: Request): Response | undefined;
  export function renderLayout(
    children: import("react").ReactNode,
    title: string | undefined,
    clientScriptSrc: string,
  ): import("react").ReactElement;
}
