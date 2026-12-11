package com.klx.learninghub.catalog.domain;

/** Categoria do diretório IFCAM. O valor no CSV é {@link #getDirectoryValue()}; no banco é o nome da constante. */
public enum IfcamCategory {
    KLX_INT("KLx_Int"),
    KLX_EXT("KLx_Ext");

    private final String directoryValue;

    IfcamCategory(String directoryValue) {
        this.directoryValue = directoryValue;
    }

    public String getDirectoryValue() {
        return directoryValue;
    }
}
