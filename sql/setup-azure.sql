-- One-time Azure SQL setup for Azure Managed Identity (system-assigned or user-assigned).
-- Connect to the target Azure SQL database as the Microsoft Entra Administrator
-- (a SQL login admin cannot execute FROM EXTERNAL PROVIDER) and replace
-- <managed-identity-name> with:
--   - the Azure resource name (Container App, App Service, VM, or ACI) for system-assigned MI, or
--   - the User-Assigned Managed Identity resource name for user-assigned MI.

IF NOT EXISTS (SELECT 1 FROM sys.database_principals WHERE name = N'<managed-identity-name>')
BEGIN
    CREATE USER [<managed-identity-name>] FROM EXTERNAL PROVIDER;
END
GO

IF IS_ROLEMEMBER(N'db_owner', N'<managed-identity-name>') <> 1
BEGIN
    ALTER ROLE db_owner ADD MEMBER [<managed-identity-name>];
END
GO

-- Optional: the application also creates and seeds dbo.author, dbo.book, and dbo.review
-- on startup over R2DBC when app.schema.init=true.
IF OBJECT_ID(N'dbo.author', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.author (
        id BIGINT IDENTITY (1, 1) NOT NULL CONSTRAINT pk_author PRIMARY KEY,
        first_name NVARCHAR(80) NOT NULL,
        last_name NVARCHAR(80) NOT NULL
    );
END
GO

IF OBJECT_ID(N'dbo.book', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.book (
        id BIGINT IDENTITY (1, 1) NOT NULL CONSTRAINT pk_book PRIMARY KEY,
        title NVARCHAR(200) NOT NULL,
        isbn NVARCHAR(17) NULL,
        published_year INT NOT NULL,
        author_id BIGINT NOT NULL,
        CONSTRAINT fk_book_author FOREIGN KEY (author_id) REFERENCES dbo.author (id),
        CONSTRAINT ck_book_published_year CHECK (published_year BETWEEN 1 AND 9999)
    );
END
GO

IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_book_author_id' AND object_id = OBJECT_ID(N'dbo.book'))
BEGIN
    CREATE INDEX ix_book_author_id ON dbo.book (author_id);
END
GO

IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ux_book_isbn' AND object_id = OBJECT_ID(N'dbo.book'))
BEGIN
    CREATE UNIQUE INDEX ux_book_isbn ON dbo.book (isbn) WHERE isbn IS NOT NULL;
END
GO

IF OBJECT_ID(N'dbo.review', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.review (
        id BIGINT IDENTITY (1, 1) NOT NULL CONSTRAINT pk_review PRIMARY KEY,
        book_id BIGINT NOT NULL,
        reviewer NVARCHAR(80) NOT NULL,
        rating INT NOT NULL,
        comment NVARCHAR(1000) NOT NULL,
        created_at DATETIME2(0) NOT NULL CONSTRAINT df_review_created_at DEFAULT SYSUTCDATETIME(),
        CONSTRAINT fk_review_book FOREIGN KEY (book_id) REFERENCES dbo.book (id) ON DELETE CASCADE,
        CONSTRAINT ck_review_rating CHECK (rating BETWEEN 1 AND 5)
    );
END
GO

IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_review_book_id' AND object_id = OBJECT_ID(N'dbo.review'))
BEGIN
    CREATE INDEX ix_review_book_id ON dbo.review (book_id);
END
GO

IF NOT EXISTS (SELECT 1 FROM dbo.author)
BEGIN
    SET IDENTITY_INSERT dbo.author ON;
    INSERT INTO dbo.author (id, first_name, last_name) VALUES
        (1, N'Ursula', N'Le Guin'),
        (2, N'Octavia', N'Butler');
    SET IDENTITY_INSERT dbo.author OFF;
END
GO

IF NOT EXISTS (SELECT 1 FROM dbo.book)
    AND EXISTS (SELECT 1 FROM dbo.author WHERE id = 1)
    AND EXISTS (SELECT 1 FROM dbo.author WHERE id = 2)
BEGIN
    SET IDENTITY_INSERT dbo.book ON;
    INSERT INTO dbo.book (id, title, isbn, published_year, author_id) VALUES
        (1, N'A Wizard of Earthsea', N'9780547773742', 1968, 1),
        (2, N'The Left Hand of Darkness', N'9780441478125', 1969, 1),
        (3, N'Kindred', N'9780807083697', 1979, 2);
    SET IDENTITY_INSERT dbo.book OFF;
END
GO

IF NOT EXISTS (SELECT 1 FROM dbo.review)
    AND EXISTS (SELECT 1 FROM dbo.book WHERE id = 1)
    AND EXISTS (SELECT 1 FROM dbo.book WHERE id = 2)
    AND EXISTS (SELECT 1 FROM dbo.book WHERE id = 3)
BEGIN
    SET IDENTITY_INSERT dbo.review ON;
    INSERT INTO dbo.review (id, book_id, reviewer, rating, comment, created_at) VALUES
        (1, 1, N'Avery Chen', 5, N'The opening title in the sample catalog.', '2026-01-15T15:00:00'),
        (2, 2, N'Avery Chen', 5, N'Second sample review, returned with the book.', '2026-01-15T15:05:00'),
        (3, 3, N'Jordan Blake', 4, N'Sample review for the second author.', '2026-01-15T15:10:00');
    SET IDENTITY_INSERT dbo.review OFF;
END
GO
