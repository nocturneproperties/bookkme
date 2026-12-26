package com.bookk.cli.legal

internal enum class LegalDocument(val word: String, val title: String, val requiredFor: String) {
    PRIVACY_POLICY(
        word = "privacy",
        title = "Privacy Policy",
        requiredFor = "every sign-up and for creating a business",
    ),
    TERMS_OF_SERVICE(
        word = "terms",
        title = "Terms of Service",
        requiredFor = "every sign-up and for creating a business",
    ),
    DATA_PROCESSING_AGREEMENT(
        word = "dpa",
        title = "Data Processing Agreement",
        requiredFor = "creating a business and for starting a demo",
    ),
}
