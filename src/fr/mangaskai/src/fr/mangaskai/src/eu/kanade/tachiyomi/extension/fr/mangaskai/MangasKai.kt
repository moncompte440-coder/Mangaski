
package eu.kanade.tachiyomi.extension.fr.mangaskai

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class MangasKai : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = this

    override fun getPopularMangaList(page: Int) =
        getSearchMangaList(page, "", FilterList())

    override fun getLatestMangaList(page: Int) =
        getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("catalogue/")
            .apply {
                if (page > 1) {
                    addPathSegment("page")
                    addPathSegment(page.toString())
                    addPathSegment("")
                }
                if (query.isNotBlank()) {
                    addQueryParameter("s", query)
                }
            }
            .build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseMangaList(document)
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select("a[href*=/manga/]")
            .filter { anchor ->
                val path = anchor.absUrl("href")
                    .toHttpUrl().pathSegments.filter { it.isNotEmpty() }

                path.size == 2 &&
                    path.firstOrNull() == "manga" &&
                    anchor.text().isNotBlank()
            }
            .distinctBy { it.absUrl("href") }
            .map { anchor ->
                SManga.create().apply {
                    url = anchor.absUrl("href")
                        .toHttpUrl().encodedPath
                    title = anchor.text().trim()
                    thumbnailUrl = anchor.selectFirst("img")
                        ?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }
                        ?.takeIf { it.isNotBlank() }
                }
            }

        val hasNextPage = document.selectFirst(
            "a.next, a[rel=next], .pagination a"
        ) != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size != 2 || segments[0] != "manga") return null

        return SManga.create().apply {
            this.url = "/manga/${segments[1]}/"
            title = ""
        }
    }

    override fun getMangaUrl(manga: SManga): String =
        if (manga.url.startsWith("http")) manga.url
        else "$baseUrl${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String =
        if (chapter.url.startsWith("http")) chapter.url
        else "$baseUrl${chapter.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(
            getMangaUrl(manga),
            Fetch.DOCUMENT,
        ).asJsoup()

        val updatedManga = parseMangaDetails(document, manga)
        val chapterList = parseChapterList(document)

        return SMangaUpdate(
            manga = updatedManga,
            chapters = chapterList,
        )
    }

    private fun parseMangaDetails(
        document: Document,
        manga: SManga,
    ): SManga {
        return manga.apply {
            title = document.selectFirst("h1")?.text()
                ?.trim()
                ?.ifBlank { null }
                ?: title

            thumbnailUrl = document.selectFirst(
                "img[src], img[data-src]"
            )?.let {
                it.absUrl("data-src").ifBlank { it.absUrl("src") }
            }?.takeIf { it.isNotBlank() }

            description = document.selectFirst(
                ".description, .summary, .synopsis, .manga-description"
            )?.text()?.trim()

            author = document.selectFirst(
                ".author, [class*=author]"
            )?.text()?.trim()?.ifBlank { null }

            genre = document.select(
                ".genres a, .genre a, [class*=genre] a"
            ).joinToString { it.text().trim() }
                .ifBlank { null }

            status = SManga.Status.UNKNOWN
            initialized = true
        }
    }

    private fun parseChapterList(
        document: Document,
    ): List<SChapter> {
        return document.select("a[href*=/chapitre-]")
            .distinctBy { it.absUrl("href") }
            .map { element ->
                SChapter.create().apply {
                    url = element.absUrl("href")
                        .removePrefix(baseUrl)
                    name = element.text().trim()
                        .ifBlank { "Chapitre" }
                }
            }
    }

    override suspend fun getPageList(
        chapter: SChapter,
    ): List<Page> {
        val document = client.get(
            getChapterUrl(chapter),
            Fetch.DOCUMENT,
        ).asJsoup()

        val images = document.select(
            ".reader img, .reading-content img, " +
                ".chapter-content img, .chapter-images img, " +
                "img[data-src], img[src]"
        )
            .mapNotNull { image ->
                val url = image.absUrl("data-src")
                    .ifBlank { image.absUrl("src") }
                    .ifBlank { image.absUrl("data-lazy-src") }

                url.takeIf {
                    it.startsWith("http") &&
                        !it.contains("logo") &&
                        !it.contains("avatar") &&
                        !it.contains("icon")
                }
            }
            .distinct()

        if (images.isEmpty()) {
            throw Exception("Aucune image trouvée dans ce chapitre.")
        }

        return images.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }
}
