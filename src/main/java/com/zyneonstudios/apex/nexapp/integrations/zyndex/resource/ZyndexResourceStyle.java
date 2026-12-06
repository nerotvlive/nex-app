package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

import java.net.URL;

/**
 * The style of a Zyndex resource
 */
public interface ZyndexResourceStyle {

    /** The URL of the background image which the NEX App will display on instance or resource pages */
    URL backgroundUrl();
    /** The URL of the icon image which the NEX App will display on instance or resource pages */
    URL iconUrl();
    /** The URL of the logo image which the NEX App will display on instance or resource pages */
    URL logoUrl();
    /** The URL of the thumbnail image which the NEX App will display on search results */
    URL thumbnailUrl();
}