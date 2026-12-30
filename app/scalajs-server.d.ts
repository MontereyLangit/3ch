declare module "scalajs:server.js" {
  export function acceptClientHints(response: Response): Response;
  export function renderLayout(
    children: import("react").ReactNode,
    title: string | undefined,
    clientScriptSrc: string,
  ): import("react").ReactElement;
}
