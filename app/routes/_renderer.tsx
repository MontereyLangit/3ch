import { reactRenderer } from "@hono/react-renderer";
import { renderLayout } from "scalajs:server.js";

const clientScriptSrc = import.meta.env.PROD ? "/static/client.js" : "/app/client.ts";

export default reactRenderer(({ children, title, authModal }) => renderLayout(children, title, clientScriptSrc, authModal));
