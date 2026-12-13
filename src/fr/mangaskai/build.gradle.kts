
import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangas Kai"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        name = "Mangas Kai"
        lang = "fr"
        baseUrl = "https://mangaskai.com"
    }
}
