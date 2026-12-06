package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

import java.util.Locale;

/** A category used to classify resources. */
public interface ZyndexResourceCategory {

    /**
     * Returns the standard category for the given type.
     * @param type the category type
     * @return the derived category
     */
    static ZyndexResourceCategory fromType(ZyndexResourceCategoryType type) {
        return type.category;
    }

    /** {@return the display title} */
    String title();
    /** {@return the identifier} */
    String id();
    /** {@return the slug} */
    String slug();
    /** {@return the category type} */
    ZyndexResourceCategoryType type();

    /**
     * Category metadata as stored in an index.
     * @param title the display title
     * @param id the identifier
     * @param slug the human-readable lookup key
     * @param type the category type
     */
    record Definition(String title, String id, String slug, ZyndexResourceCategoryType type)
            implements ZyndexResourceCategory {
    }

    /** Supported category types. */
    enum ZyndexResourceCategoryType {

        /** A user-defined category. */
        CUSTOM("Custom"),
        /** A library category. */
        LIBRARY("Library");

        /** Standard metadata for this type. */
        private final Definition category;

        /** @param title the display title for the standard category */
        ZyndexResourceCategoryType(String title) {
            String slug = name().toLowerCase(Locale.ROOT);
            category = new Definition(title, slug, slug, this);
        }
    }
}
