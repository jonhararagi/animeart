package com.jonhararagi.animeart

import com.jonhararagi.animeart.security.AppAssetUrlPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppAssetUrlPolicyTest {
    @Test
    fun acceptsOnlyPackagedEditorAssets() {
        assertTrue(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net/assets/web/index.html"
        ))
        assertTrue(AppAssetUrlPolicy.isTrustedUrl(
            "https://APPASSETS.ANDROIDPLATFORM.NET/assets/web/domain/model.mjs?v=82"
        ))
    }

    @Test
    fun rejectsOtherHostsAndLookalikeHosts() {
        assertFalse(AppAssetUrlPolicy.isTrustedUrl("https://example.com/assets/web/index.html"))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net.example.com/assets/web/index.html"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets-androidplatform.net/assets/web/index.html"
        ))
    }

    @Test
    fun rejectsNonHttpsAndNonDefaultPorts() {
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "http://appassets.androidplatform.net/assets/web/index.html"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net:8443/assets/web/index.html"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "file:///android_asset/web/index.html"
        ))
    }

    @Test
    fun rejectsCredentialsAndPathsOutsideEditorAssets() {
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://attacker@appassets.androidplatform.net/assets/web/index.html"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net/assets/private/secret.txt"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net/assets/webfoo/index.html"
        ))
    }

    @Test
    fun rejectsEncodedAndLiteralPathTraversal() {
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net/assets/web/%2e%2e/private.txt"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net/assets/web/../private.txt"
        ))
        assertFalse(AppAssetUrlPolicy.isTrustedUrl(
            "https://appassets.androidplatform.net/assets/web/%2f%2fevil"
        ))
    }
}
