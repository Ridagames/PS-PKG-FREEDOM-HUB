module com.ridagames.pkgfreedom {
    requires kotlin.stdlib;
    requires java.desktop;
    requires java.net.http;
    requires javafx.controls;
    requires javafx.media;

    exports com.ridagames.pkgfreedom;
    opens com.ridagames.pkgfreedom to javafx.graphics;
}
