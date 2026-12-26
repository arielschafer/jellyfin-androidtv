package org.jellyfin.androidtv.casa

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.android.ext.android.inject
import timber.log.Timber

/**
 * Plays a trailer using the embedded player of YouTube. Opens the YouTube app when the video can't be embedded.
 */
class TrailerFragment : Fragment() {
	companion object {
		const val VIDEO = "video"
		private const val SEEK_SECONDS = 10
		private const val ORIGEN = "https://${BuildConfig.APPLICATION_ID}"
		private const val YOUTUBE_TV = "com.google.android.youtube.tv"
		private val VIDEO_REGEX = Regex("[A-Za-z0-9_-]{11}")
	}

	private val navigationRepository by inject<NavigationRepository>()
	private var webView: WebView? = null
	private var cerrado = false

	@SuppressLint("SetJavaScriptEnabled")
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val layout = FrameLayout(requireContext()).apply {
			setBackgroundColor(android.graphics.Color.BLACK)
			isFocusable = true
			isFocusableInTouchMode = true
			setOnKeyListener { _, keyCode, event -> onKey(keyCode, event) }
		}

		val video = arguments?.getString(VIDEO)?.takeIf { it.matches(VIDEO_REGEX) }
		if (video == null) {
			layout.post { cerrar() }
			return layout
		}

		try {
			webView = WebView(requireContext()).apply {
				setBackgroundColor(android.graphics.Color.BLACK)
				isFocusable = false
				settings.javaScriptEnabled = true
				settings.mediaPlaybackRequiresUserGesture = false
				webChromeClient = WebChromeClient()
				webViewClient = object : WebViewClient() {
					// Serve the page as a normal website, YouTube refuses to play videos in pages without a real address
					override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
						if (request.url.toString() != "$ORIGEN/trailer") null
						else WebResourceResponse("text/html", "utf-8", pagina(video).byteInputStream())
				}
				if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
				addJavascriptInterface(Puente(video), "Puente")
				// YouTube requires the app to identify itself
				loadUrl("$ORIGEN/trailer")
			}
			layout.addView(webView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
		} catch (@Suppress("TooGenericExceptionCaught") err: RuntimeException) {
			// Thrown when the device has no web view
			Timber.w(err, "Unable to create web view")
			layout.post { abrirAfuera(video) }
		}
		return layout
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		view.requestFocus()
	}

	override fun onPause() {
		super.onPause()
		webView?.evaluateJavascript("window.p&&p.pauseVideo&&p.pauseVideo()", null)
		webView?.onPause()
	}

	override fun onResume() {
		super.onResume()
		webView?.onResume()
		view?.requestFocus()
	}

	override fun onDestroyView() {
		webView?.destroy()
		webView = null
		super.onDestroyView()
	}

	private fun onKey(keyCode: Int, event: KeyEvent): Boolean {
		val script = when (keyCode) {
			KeyEvent.KEYCODE_DPAD_CENTER,
			KeyEvent.KEYCODE_ENTER,
			KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
			KeyEvent.KEYCODE_MEDIA_PLAY,
			KeyEvent.KEYCODE_MEDIA_PAUSE -> "p.getPlayerState()==1?p.pauseVideo():p.playVideo()"

			KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> "p.seekTo(p.getCurrentTime()-$SEEK_SECONDS,true)"
			KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "p.seekTo(p.getCurrentTime()+$SEEK_SECONDS,true)"
			KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> return true
			else -> return false
		}
		if (event.action == KeyEvent.ACTION_DOWN) webView?.evaluateJavascript("window.p&&p.playVideo&&($script)", null)
		return true
	}

	private fun cerrar() {
		if (cerrado || !isAdded) return
		cerrado = true
		navigationRepository.goBack()
	}

	private fun abrirAfuera(video: String) {
		if (cerrado || !isAdded) return
		val url = "https://www.youtube.com/watch?v=$video".toUri()
		val abierto = listOf(
			Intent(Intent.ACTION_VIEW, url).setPackage(YOUTUBE_TV),
			Intent(Intent.ACTION_VIEW, "vnd.youtube:$video".toUri()),
			Intent(Intent.ACTION_VIEW, url),
		).any { intent -> runCatching { startActivity(intent) }.onFailure { Timber.w(it, "Unable to open YouTube") }.isSuccess }
		if (!abierto) Toast.makeText(requireContext(), "Este tráiler no se puede reproducir", Toast.LENGTH_LONG).show()
		cerrar()
	}

	private inner class Puente(private val video: String) {
		@JavascriptInterface
		fun fin() {
			view?.post { cerrar() }
		}

		@JavascriptInterface
		fun aviso(mensaje: String) { android.util.Log.i("TRAILERX", mensaje) }

		@JavascriptInterface
		fun error(codigo: Int) {
			android.util.Log.w("TRAILERX", "error $codigo"); Timber.w("YouTube error %d", codigo)
			view?.post { abrirAfuera(video) }
		}
	}

	private fun pagina(video: String) = """
		<!doctype html>
		<html><head><meta name="viewport" content="width=device-width"><meta name="referrer" content="strict-origin-when-cross-origin">
		<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#v{width:100%;height:100%;border:0}</style></head>
		<body><div id="v"></div><script>
		var p,hosts=['https://www.youtube.com','https://www.youtube-nocookie.com'],n=0;
		function onYouTubeIframeAPIReady(){
			p=new YT.Player('v',{host:hosts[n],width:'100%',height:'100%',videoId:'$video',
				playerVars:{autoplay:1,controls:0,rel:0,playsinline:1,fs:0,disablekb:1,iv_load_policy:3,hl:'es',cc_lang_pref:'es',cc_load_policy:1,origin:location.origin,widget_referrer:location.origin},
				events:{onReady:function(e){e.target.playVideo()},
					onStateChange:function(e){Puente.aviso('state '+e.data+' '+hosts[n]);if(e.data===0)Puente.fin()},
					onError:function(e){Puente.aviso('error '+e.data+' '+hosts[n]+' '+document.referrer+' '+location.href);if(++n<hosts.length){p.destroy();document.body.insertAdjacentHTML('afterbegin','<div id="v"></div>');onYouTubeIframeAPIReady()}else Puente.error(e.data)}}});
		}
		</script><script src="https://www.youtube.com/iframe_api" onerror="Puente.error(0)"></script></body></html>
	""".trimIndent()
}
