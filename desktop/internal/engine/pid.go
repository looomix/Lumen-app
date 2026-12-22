package engine

import "os"

func pidValue() int { return os.Getpid() }
