package com.example.lifetrackerpoc.poc

object CommandParserProvider {
    fun create(): CommandParser = HybridCommandParser()
}
