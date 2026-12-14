/** What the browser tells about its 3D support, shown in the settings to help with display problems. */
export interface WebglInfo {
    /** The WebGL version, `null` if WebGL is not available. */
    version: string | null;
    /** The graphics card or driver the browser uses, `null` if the browser hides it. */
    renderer: string | null;
}

/**
 * Asks the browser for a small WebGL context and reads its version and renderer, then releases the context again.
 */
export function describeWebgl(): WebglInfo {
    const canvas = document.createElement('canvas');
    let context: WebGLRenderingContext | WebGL2RenderingContext | null = null;
    try {
        context = canvas.getContext('webgl2') ?? canvas.getContext('webgl');
    } catch {
        context = null;
    }
    if (!context) {
        return {version: null, renderer: null};
    }
    const debug = context.getExtension('WEBGL_debug_renderer_info');
    const renderer = debug ? String(context.getParameter(debug.UNMASKED_RENDERER_WEBGL)) : String(context.getParameter(context.RENDERER));
    const version = String(context.getParameter(context.VERSION));
    context.getExtension('WEBGL_lose_context')?.loseContext();
    return {version, renderer};
}
