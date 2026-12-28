/** The areas of the local files the app scheme serves. */
export type LocalFileArea = 'screenshots' | 'style';

/**
 * @param place the address of the page, `location` by default
 * @returns `true` if the page was loaded through the app scheme of the native windows (`nex://localhost`,
 * `https://nex.localhost` on Windows). Only there the backend serves local files, not on the dev server or the web.
 */
export const servedByApp = (place: Pick<Location, 'protocol' | 'hostname'> = location): boolean =>
    place.protocol === 'nex:' || place.hostname === 'nex.localhost';

/**
 * The address of a picture of an instance that the app scheme serves as a file (`LocalFiles` in the backend), so it
 * doesn't come as `data:` text over IPC. The version is the modification time of the file: with the right one the
 * picture is cached for good, a changed file gets a new address.
 *
 * @param area     `screenshots` for a screenshot of the game, `style` for a picture chosen in the app
 * @param instance the id of the instance
 * @param name     the file name of the screenshot or the kind of picture (`background`, `icon` …)
 * @param modified the modification time of the file in milliseconds
 * @param place    the address of the page, `location` by default
 * @returns the address, `null` if the page isn't served by the app (then the picture has to come over IPC)
 */
export const localFileUrl = (area: LocalFileArea, instance: string, name: string, modified: number, place: Pick<Location, 'protocol' | 'hostname'> = location): string | null =>
    servedByApp(place) ? `/_local/${area}/${encodeURIComponent(instance)}/${encodeURIComponent(name)}?v=${modified}` : null;

/**
 * Gives back an address made with `URL.createObjectURL`; other addresses (local files, `data:`) need nothing.
 *
 * @param url an address, `null` or `undefined` for none
 */
export const releaseUrl = (url: string | null | undefined): void => {
    if (url?.startsWith('blob:')) URL.revokeObjectURL(url);
};
