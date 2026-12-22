//go:build windows

package engine

const (
	warpscoutBinaryName = "warpscout.exe"
	mihomoBinaryName    = "mihomo.exe"

	warpscoutVersion = "0.19.0"
	warpscoutURL     = "https://github.com/vernette/warpscout/releases/download/v0.19.0/warpscout_0.19.0_windows_amd64.zip"
	warpscoutSize    = 5259624
	warpscoutSHA     = "94116bf3a5f1a27e9c042693254b1461c90fb97e699bbc9649a730955343f804"

	mihomoVersion = "1.19.35"
	mihomoURL     = "https://github.com/MetaCubeX/mihomo/releases/download/v1.19.35/mihomo-windows-amd64-compatible-v1.19.35.zip"
	mihomoSize    = 22436776
	mihomoSHA     = "ef7dd4dfd66a3c0f89325b6a69a946ca0962f5419c2e35df70d64647cde5dc6a"
)

func platformCoreSpecs(e *Engine) []coreSpec {
	return []coreSpec{
		{Key: "warpscout", DisplayName: "warpscout scan engine", Version: warpscoutVersion, URL: warpscoutURL,
			ArchiveSize: warpscoutSize, ArchiveSHA: warpscoutSHA, ArchiveKind: "zip",
			ExeName: warpscoutBinaryName, Dst: e.warpscoutPath(), MaxExeSize: 96 << 20},
		{Key: "mihomo", DisplayName: "mihomo routing core", Version: mihomoVersion, URL: mihomoURL,
			ArchiveSize: mihomoSize, ArchiveSHA: mihomoSHA, ArchiveKind: "zip",
			ExeName: mihomoBinaryName, Dst: e.mihomoPath(), MaxExeSize: maxExecutableLen},
	}
}