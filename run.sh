#!/bin/sh
javac -d out -sourcepath src src/bookexchange/Main.java && java -cp out bookexchange.Main
