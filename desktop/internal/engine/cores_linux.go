//go:build linux && amd64

package engine

const (
	warpscoutBinaryName = "warpscout"
	mihomoBinaryName    = "mihomo"

	warpscoutVersion = "0.19.0"
	warpscoutURL     = "https://github.com/vernette/warpscout/releases/download/v0.19.0/warpscout_0.19.0_linux_amd64.tar.gz"
	warpscoutSize    = 3895579
	warpscoutSHA     = "7cc3793a613c2e34bf63341c85dbe07660d07178a7abcb15b65022c400c21f37"

	mihomoVersion = "1.19.35"
	mihomoURL     = "https://github.com/MetaCubeX/mihomo/releases/download/v1.19.35/mihomo-linux-amd64-compatible-v1.19.35.gz"
	mihomoSize    = 22782316
	mihomoSHA     = "798912cbd19709af3851cfa774870c60750f6475d78dbf3379b56c68cd81ed6f"
)

func platformCoreSpecs(e *Engine) []coreSpec {
	return []coreSpec{
		{Key: "warpscout", DisplayName: "warpscout scan engine", Version: warpscoutVersion, URL: warpscoutURL,
			ArchiveSize: warpscoutSize, ArchiveSHA: warpscoutSHA, ArchiveKind: "tar.gz",
			ExeName: warpscoutBinaryName, Dst: e.warpscoutPath(), MaxExeSize: 96 << 20},
		{Key: "mihomo", DisplayName: "mihomo routing core", Version: mihomoVersion, URL: mihomoURL,
			ArchiveSize: mihomoSize, ArchiveSHA: mihomoSHA, ArchiveKind: "gz",
			ExeName: mihomoBinaryName, Dst: e.mihomoPath(), MaxExeSize: maxExecutableLen},
	}
}