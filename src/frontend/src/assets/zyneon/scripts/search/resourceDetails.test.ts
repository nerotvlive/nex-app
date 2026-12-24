import {describe, expect, it} from 'vitest';
import {mapCurseforgeFile, mapCurseforgeProject, mapModrinthProject, mapModrinthVersion, resourcePath, shortAuthors, sortGameVersions} from './resourceDetails';

describe('resourceDetails', () => {
    it('shows the first three authors and counts the rest', () => {
        expect(shortAuthors(['A', 'B'])).toEqual({shown: 'A, B', more: 0});
        expect(shortAuthors(['A', 'B', 'C', 'D', 'E'])).toEqual({shown: 'A, B, C', more: 2});
    });

    it('sorts releases newest first, then the rest', () => {
        expect(sortGameVersions(['1.9', '1.20.1', '24w01a', '1.20.1', '1.21'])).toEqual(['1.21', '1.20.1', '1.9', '24w01a']);
    });

    it('maps a Modrinth project, the owner is the first author', () => {
        const details = mapModrinthProject({
            id: 'AABB', slug: 'sodium', project_type: 'mod', title: 'Sodium', description: 'Fast', body: '# Hi', icon_url: null,
            downloads: 5, followers: 2, updated: 'u', published: 'p', categories: ['optimization'], additional_categories: ['kitchen-sink'],
            game_versions: ['1.20.1', '1.21'], loaders: ['fabric', 'neoforge'], gallery: [{url: 'https://x/1.png', title: null}],
            issues_url: 'https://x/issues', source_url: null, wiki_url: null, discord_url: null, donation_urls: [{url: 'https://x/donate'}],
        }, [{role: 'Member', user: {username: 'b'}}, {role: 'Owner', user: {username: 'a'}}]);
        expect(details.authors).toEqual(['a', 'b']);
        expect(details.categories).toEqual(['Optimization', 'Kitchen-Sink']);
        expect(details.loaders).toEqual(['Fabric', 'NeoForge']);
        expect(details.gameVersions).toEqual(['1.21', '1.20.1']);
        expect(details.links.map((l) => l.kind)).toEqual(['issues', 'donation']);
        expect(details.url).toBe('https://modrinth.com/mod/sodium');
        expect(details.gallery[0].title).toBe('');
    });

    it('maps a CurseForge project and knows the loader ids', () => {
        const details = mapCurseforgeProject({
            id: 7, name: 'JEI', summary: 's', description: '<p>x</p>', downloadCount: 9, dateCreated: 'c', dateModified: 'm',
            logo: {thumbnailUrl: 't', url: 'u'}, authors: ['mezz'], categories: [{id: 1, name: 'Technology'}], gameVersions: ['1.20.1'],
            modLoaders: [1, 4, 0, 6], screenshots: [{title: 'a', url: 'https://x/a.png'}],
            links: {websiteUrl: 'https://www.curseforge.com/x', wikiUrl: '', issuesUrl: 'https://x/i', sourceUrl: ''},
        });
        expect(details.loaders).toEqual(['Forge', 'Fabric', 'NeoForge']);
        expect(details.id).toBe('7');
        expect(details.iconUrl).toBe('u');
        expect(details.links.map((l) => l.kind)).toEqual(['issues']);
        expect(details.url).toBe('https://www.curseforge.com/x');
    });
    it('names the project at every source in the address', () => {
        expect(resourcePath([{id: 'modrinth', projectId: 'AANobbMI', url: ''}, {id: 'curseforge', projectId: '394468', url: ''}]))
            .toBe('/resource?source=modrinth&modrinth=AANobbMI&curseforge=394468');
    });

    it('maps a Modrinth version without the minecraft loader', () => {
        const version = mapModrinthVersion({id: 'v', name: 'Sodium 0.6', version_number: 'mc1.21-0.6.0', version_type: 'beta', date_published: 'd', downloads: 4,
            game_versions: ['1.20.1', '1.21'], loaders: ['fabric', 'minecraft']});
        expect(version.type).toBe('beta');
        expect(version.number).toBe('mc1.21-0.6.0');
        expect(version.loaders).toEqual(['Fabric']);
        expect(version.gameVersions).toEqual(['1.21', '1.20.1']);
    });

    it('splits the mixed game versions of a CurseForge file', () => {
        const version = mapCurseforgeFile({id: 5, displayName: 'JEI 1.0', fileName: 'jei.jar', releaseType: 3, fileDate: 'd', downloadCount: 1,
            gameVersions: ['Forge', '1.20.1', 'Client', 'NeoForge', 'Java 17', '1.21']});
        expect(version.type).toBe('alpha');
        expect(version.gameVersions).toEqual(['1.21', '1.20.1']);
        expect(version.loaders).toEqual(['Forge', 'NeoForge']);
        expect(version.number).toBe('jei.jar');
    });
    it('keeps the dependencies of a version that the page shows', () => {
        const modrinth = mapModrinthVersion({id: 'v', name: 'A', version_number: '1', version_type: 'release', date_published: 'd', downloads: 0,
            game_versions: ['1.21'], loaders: ['fabric'], dependencies: [
                {project_id: 'P1', version_id: null, dependency_type: 'required'},
                {project_id: null, version_id: 'V2', dependency_type: 'required'},
                {project_id: 'P3', version_id: null, dependency_type: 'incompatible'},
                {project_id: 'P4', version_id: null, dependency_type: 'something'},
            ]});
        expect(modrinth.dependencies).toEqual([{project: 'P1', type: 'required'}, {project: 'P3', type: 'incompatible'}]);
        const curseforge = mapCurseforgeFile({id: 1, displayName: 'B', fileName: 'b.jar', releaseType: 1, fileDate: 'd', downloadCount: 0,
            gameVersions: ['1.21'], dependencies: [{modId: 10, relationType: 3}, {modId: 11, relationType: 2}, {modId: 12, relationType: 4}, {modId: 13, relationType: 6}]});
        expect(curseforge.dependencies).toEqual([{project: '10', type: 'required'}, {project: '11', type: 'optional'}, {project: '13', type: 'embedded'}]);
    });
});
