declare module "scalajs:server.js" {
  export function authApi(request: Request, env: unknown): Promise<Response>;
  export function acceptClientHints(response: Response): Response;
  export function renderLayout(
    children: import("react").ReactNode,
    title: string | undefined,
    clientScriptSrc: string,
    authModal: boolean | undefined,
  ): import("react").ReactElement;
}
