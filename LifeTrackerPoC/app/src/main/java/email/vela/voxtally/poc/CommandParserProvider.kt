package email.vela.voxtally.poc

object CommandParserProvider {
    fun create(): CommandParser = AdaptiveCommandParser()
}
