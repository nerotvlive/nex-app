package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/** A category used to classify resources. */
public interface ZyndexResourceCategory {

    /**
     * Creates a category with a title and slug derived from its type.
     * @param type the category type
     * @return the derived category
     */
    static ZyndexResourceCategory fromType(ZyndexResourceCategoryType type) {
        String slug = type.toString().toLowerCase();
        String title;
        if (slug.isBlank()) {
            title = null;
        } else {
            title = slug.substring(0, 1).toUpperCase() + slug.substring(1);
        }

        return new ZyndexResourceCategory() {
            @Override
            public String title() {
                return title;
            }

            @Override @Deprecated
            public String id() {
                return slug;
            }

            @Override
            public String slug() {
                return slug;
            }

            @Override
            public ZyndexResourceCategoryType type() {
                return type;
            }
        };
    }

    /** @return the display title */
    String title();
    /** @return the identifier */
    String id();
    /** @return the slug */
    String slug();
    /** @return the category type */
    ZyndexResourceCategoryType type();

    /** Supported category types. */
    enum ZyndexResourceCategoryType {

        CUSTOM,
        LIBRARY
    }
}