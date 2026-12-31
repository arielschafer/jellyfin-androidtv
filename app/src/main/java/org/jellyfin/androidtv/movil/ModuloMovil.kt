package org.jellyfin.androidtv.movil

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val movilModule = module {
	single { DescargasMovil(androidContext(), get(), get(), get()) }
	single { SesionMovil(androidContext(), get(), get(), get(), get(), get(), get(), get(), get()) }
	single { Transmision(androidContext(), get(), get(), get(), get(), get(), get()) }
}
