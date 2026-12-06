package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

import java.net.URL;

/** Artwork displayed with a resource. */
public interface ZyndexResourceStyle {

    /** {@return the URL of the background image displayed on detail pages} */
    URL backgroundUrl();
    /** {@return the URL of the icon image displayed on detail pages} */
    URL iconUrl();
    /** {@return the URL of the logo image displayed on detail pages} */
    URL logoUrl();
    /** {@return the URL of the thumbnail displayed in search results} */
    URL thumbnailUrl();
}
