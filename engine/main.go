package main

// c-shared requires a main package, but it never runs as an executable.
// jni.go is only compiled for android; this file satisfies the main package for Linux CI go vet/build.
func main() {}
