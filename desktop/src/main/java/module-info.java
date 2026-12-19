module com.ridagames.pkgfreedom {
    requires kotlin.stdlib;
    requires java.desktop;
    requires javafx.controls;
    requires javafx.media;

    exports com.ridagames.pkgfreedom;
    opens com.ridagames.pkgfreedom to javafx.graphics;
}
