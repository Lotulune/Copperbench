/*
 * MCreator (https://mcreator.net/)
 * Copyright (C) 2020 Pylo and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package net.mcreator.io.zip;

import net.mcreator.io.OS;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public class ZipIO {

	private static final Logger LOG = LogManager.getLogger("ZipIO");
	private static final int MAX_EXTRACTED_ENTRIES = 100_000;
	private static final long MAX_EXTRACTED_ENTRY_BYTES = 1L << 30;
	private static final long MAX_EXTRACTED_TOTAL_BYTES = 8L << 30;
	private static final long MAX_COMPRESSION_RATIO = 1_000;
	private static final int WINDOWS_PUBLISH_ATTEMPTS = 8;
	private static final long WINDOWS_PUBLISH_RETRY_DELAY_MILLIS = 50;

	public static ZipFile openZipFile(File zipFile) throws IOException {
		try {
			return new ZipFile(zipFile);
		} catch (ZipException e) {
			return new ZipFile(zipFile, Charset.forName("cp437"));
		}
	}

	public static void unzip(String strZipFile, String dst) throws IOException {
		Path destination = new File(dst).toPath().toAbsolutePath().normalize();
		Path parent = destination.getParent();
		if (parent == null)
			throw new IOException("Archive destination has no parent directory: " + destination);
		Files.createDirectories(parent);
		if (Files.exists(destination) && (!Files.isDirectory(destination) || !isDirectoryEmpty(destination)))
			throw new IOException("Archive destination must be an empty directory: " + destination);

		Path staging = Files.createTempDirectory(parent, ".mcreator-unzip-");
		boolean published = false;
		try {
			extractToStaging(new File(strZipFile), staging);
			if (Files.exists(destination))
				Files.delete(destination);
			publishStaging(staging, destination);
			published = true;
		} finally {
			if (!published)
				deleteTree(staging);
		}
	}

	static void publishStaging(Path staging, Path destination) throws IOException {
		int attempts = OS.getOS() == OS.WINDOWS ? WINDOWS_PUBLISH_ATTEMPTS : 1;
		for (int attempt = 1; attempt <= attempts; attempt++) {
			try {
				moveStaging(staging, destination);
				return;
			} catch (AccessDeniedException exception) {
				if (attempt == attempts)
					throw exception;
				try {
					Thread.sleep(WINDOWS_PUBLISH_RETRY_DELAY_MILLIS);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					exception.addSuppressed(interrupted);
					throw exception;
				}
			}
		}
	}

	private static void moveStaging(Path staging, Path destination) throws IOException {
		try {
			Files.move(staging, destination, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException ignored) {
			Files.move(staging, destination);
		}
	}

	private static void extractToStaging(File archive, Path staging) throws IOException {
		long totalBytes = 0;
		int entryCount = 0;
		try (ZipFile zipFile = openZipFile(archive)) {
			Enumeration<? extends ZipEntry> entries = zipFile.entries();
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				if (++entryCount > MAX_EXTRACTED_ENTRIES)
					throw new IOException("Archive contains too many entries");
				Path target = safeExtractionTarget(staging, entry.getName());
				validateDeclaredSize(entry);
				if (entry.isDirectory()) {
					Files.createDirectories(target);
					continue;
				}
				Files.createDirectories(target.getParent());
				long entryBytes = 0;
				try (InputStream input = zipFile.getInputStream(entry);
						OutputStream output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
					byte[] buffer = new byte[8192];
					int read;
					while ((read = input.read(buffer)) != -1) {
						entryBytes += read;
						totalBytes += read;
						if (entryBytes > MAX_EXTRACTED_ENTRY_BYTES || totalBytes > MAX_EXTRACTED_TOTAL_BYTES)
							throw new IOException("Archive exceeds the extraction size limit");
						output.write(buffer, 0, read);
					}
				}
				// Restore the original modification time stored in the ZIP entry (see createZipEntry)
				if (entry.getTime() > 0)
					Files.setLastModifiedTime(target, FileTime.fromMillis(entry.getTime()));
			}
		}
	}

	private static Path safeExtractionTarget(Path staging, String entryName) throws IOException {
		if (entryName == null || entryName.isBlank())
			throw new IOException("Archive contains an empty entry name");
		Path target = staging.resolve(entryName).normalize();
		if (!target.startsWith(staging))
			throw new IOException("Archive entry escapes the destination: " + entryName);
		return target;
	}

	private static void validateDeclaredSize(ZipEntry entry) throws IOException {
		long size = entry.getSize();
		long compressedSize = entry.getCompressedSize();
		if (size > MAX_EXTRACTED_ENTRY_BYTES)
			throw new IOException("Archive entry is too large: " + entry.getName());
		if (size > 0 && compressedSize > 0 && size / compressedSize > MAX_COMPRESSION_RATIO)
			throw new IOException("Archive entry has an unsafe compression ratio: " + entry.getName());
	}

	private static boolean isDirectoryEmpty(Path directory) throws IOException {
		try (var entries = Files.newDirectoryStream(directory)) {
			return !entries.iterator().hasNext();
		}
	}

	private static void deleteTree(Path root) {
		if (!Files.exists(root))
			return;
		try (var paths = Files.walk(root)) {
			paths.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException exception) {
					LOG.warn("Could not remove failed archive extraction path {}", path, exception);
				}
			});
		} catch (IOException exception) {
			LOG.warn("Could not clean failed archive extraction directory {}", root, exception);
		}
	}

	public static void iterateZip(File zipFilePointer, Consumer<ZipEntry> action, boolean sortByName) {
		try (ZipFile zipFile = openZipFile(zipFilePointer)) {
			List<? extends ZipEntry> entries = Collections.list(zipFile.entries());
			if (sortByName)
				entries.sort(Comparator.comparing(ZipEntry::getName));
			entries.forEach(action);
		} catch (IOException e) {
			reportError("Iterate zip", zipFilePointer.getAbsolutePath(), e);
		}
	}

	public static <T> T readFileInZip(File zipFilePointer, String path, BiFunction<ZipFile, ZipEntry, T> transformer) {
		if (path.startsWith("/"))
			path = path.substring(1);

		try (ZipFile zipFile = openZipFile(zipFilePointer)) {
			Enumeration<? extends ZipEntry> entries = zipFile.entries();
			while (entries.hasMoreElements()) {
				ZipEntry zipEntry = entries.nextElement();
				if (zipEntry.toString().equals(path)) {
					return transformer.apply(zipFile, zipEntry);
				}
			}
		} catch (IOException e) {
			reportError("Read file in zip", zipFilePointer.getAbsolutePath(), e);
		}
		return null;
	}

	public static String entryToString(ZipFile file, ZipEntry entry) {
		StringBuilder sb = new StringBuilder();
		try (BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(file.getInputStream(entry)))) {
			String line;
			while ((line = bufferedReader.readLine()) != null) {
				sb.append(line).append("\n");
			}
		} catch (IOException e) {
			reportError("Read entry to string", entry.getName(), e);
		}
		return sb.toString();
	}

	public static String readCodeInZip(File zipFilePointer, String path) {
		return readFileInZip(zipFilePointer, path, ZipIO::entryToString);
	}

	public static void zipDir(String dirName, String nameZipFile, String... excludes) throws IOException {
		if (!new File(nameZipFile).getParentFile().isDirectory())
			new File(nameZipFile).getParentFile().mkdirs();

		File targetZipFile = new File(nameZipFile).getCanonicalFile();

		FileOutputStream fw = new FileOutputStream(nameZipFile);
		ZipOutputStream zip = new ZipOutputStream(fw);
		File dir = new File(dirName);
		File[] all = dir.listFiles();
		if (all != null) {
			for (File el : all) {
				if (Files.isSymbolicLink(el.toPath()))
					continue;

				if (el.getCanonicalFile().equals(targetZipFile))
					continue;

				if (el.isDirectory() && Arrays.asList(excludes).contains(el.getName() + "/"))
					continue;

				if (el.isFile() && Arrays.asList(excludes).contains("#" + el.getName()))
					continue;

				if (el.isDirectory())
					addFolderToZip("", el.getAbsolutePath(), zip, targetZipFile, excludes);
				else
					addFileToZip("", el.getAbsolutePath(), zip, false, targetZipFile, excludes);
			}
		}
		zip.close();
		fw.close();
	}

	private static void addFolderToZip(String path, String srcFolder, ZipOutputStream zip, File targetZipFile,
			String... excludes) throws IOException {

		if (Arrays.asList(excludes).contains(path + "/"))
			return;

		File folder = new File(srcFolder);
		String[] filesin = folder.list();
		if (filesin != null && filesin.length == 0) {
			addFileToZip(path, srcFolder, zip, true, targetZipFile, excludes);
		} else {
			for (String fileName : filesin != null ? filesin : new String[0]) {
				if (Arrays.asList(excludes).contains("#" + fileName))
					continue;

				if (path.isEmpty()) {
					addFileToZip(folder.getName(), srcFolder + "/" + fileName, zip, false, targetZipFile, excludes);
				} else {
					addFileToZip(path + "/" + folder.getName(), srcFolder + "/" + fileName, zip, false, targetZipFile,
							excludes);
				}
			}
		}
	}

	private static void addFileToZip(String path, String srcFile, ZipOutputStream zip, boolean isDirFile,
			File targetZipFile, String... excludes) throws IOException {
		File file = new File(srcFile);

		if (Files.isSymbolicLink(file.toPath()))
			return;

		if (file.getCanonicalFile().equals(targetZipFile))
			return;

		if (isDirFile) {
			zip.putNextEntry(createZipEntry(path + "/" + file.getName() + "/", file));
			zip.closeEntry();
		} else {
			if (file.isDirectory()) {
				addFolderToZip(path, srcFile, zip, targetZipFile, excludes);
			} else {
				byte[] buf = new byte[8192];
				int len;
				FileInputStream in = new FileInputStream(srcFile);
				String entryName = path.isEmpty() ? file.getName() : path + "/" + file.getName();
				zip.putNextEntry(createZipEntry(entryName, file));
				while ((len = in.read(buf)) > 0) {
					zip.write(buf, 0, len);
				}
				in.close();
				zip.closeEntry();
			}
		}
	}

	public static boolean checkIfZip(File zipfile) {
		try (RandomAccessFile raf = new RandomAccessFile(zipfile, "r")) {
			return raf.readInt() == 0x504B0304;
		} catch (IOException e) {
			return false;
		}
	}

	public static boolean checkIfJMod(File zipfile) {
		try (RandomAccessFile raf = new RandomAccessFile(zipfile, "r")) {
			return raf.readInt() == 0x4A4D0100;
		} catch (IOException e) {
			return false;
		}
	}

	private static ZipEntry createZipEntry(String name, File source) {
		ZipEntry entry = new ZipEntry(name);
		entry.setTime(source.lastModified());
		if (name.endsWith("/")) {
			entry.setSize(0);
			entry.setCrc(0);
			entry.setMethod(ZipEntry.STORED);
		}
		return entry;
	}

	private static void reportError(String action, String path, Throwable exception) {
		LOG.error("{}: {} - for file: {}", action, exception.getMessage(), path, exception);
	}

}
