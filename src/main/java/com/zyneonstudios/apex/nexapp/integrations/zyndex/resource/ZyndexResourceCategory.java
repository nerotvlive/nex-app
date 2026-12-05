package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/** A category used to classify resources. */
public interface ZyndexResourceCategory {

    /**
     * Creates a category with a title and slug derived from its type.
     * @param type the category type
     * @return the derived category
     */
    static ZyndexResourceCategory getFromType(ZyndexResourceCategoryType type) {
        String slug = type.toString().toLowerCase();
        String title;
        if (slug.isBlank()) {
            title = null;
        } else {
            title = slug.substring(0, 1).toUpperCase() + slug.substring(1);
        }

        return new ZyndexResourceCategory() {
            @Override
            public String getTitle() {
                return title;
            }

            @Override @Deprecated
            public String getId() {
                return slug;
            }

            @Override
            public String getSlug() {
                return slug;
            }

            @Override
            public ZyndexResourceCategoryType getType() {
                return type;
            }
        };
    }

    /** @return the display title */
    String getTitle();
    /** @return the identifier */
    String getId();
    /** @return the slug */
    String getSlug();
    /** @return the category type */
    ZyndexResourceCategoryType getType();

    /** Supported category types. */
    enum ZyndexResourceCategoryType {

        CUSTOM,
        LIBRARY
    }
}