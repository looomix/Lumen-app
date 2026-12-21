// Package webui embeds the static desktop user interface served by the engine.
package webui

import (
	"embed"
	"io/fs"
)

//go:embed assets
var embedded embed.FS

// Assets returns the embedded asset filesystem rooted at the assets folder.
func Assets() fs.FS {
	sub, err := fs.Sub(embedded, "assets")
	if err != nil {
		panic(err)
	}
	return sub
}