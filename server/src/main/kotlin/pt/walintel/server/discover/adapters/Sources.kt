package pt.walintel.server.discover.adapters

import pt.walintel.server.discover.OfferSource
import pt.walintel.server.read.PageFetcher
import pt.walintel.server.read.StorePacer

/**
 * As lojas com adaptador directo, por ordem: PCDiga (sem adaptador: a página não carrega nem no
 * Chromium por omissão), Globaldata, PCComponentes, Worten e Rádio Popular (só com browser), Amazon.es.
 */
fun defaultSources(http: PageFetcher, browser: PageFetcher, pacer: StorePacer): List<OfferSource> = listOf(
    GlobaldataAdapter(http, pacer),
    PcComponentesAdapter(http, pacer),
    WortenAdapter(browser, pacer),
    RadioPopularAdapter(browser, pacer),
    AmazonEsAdapter(http, pacer),
)
